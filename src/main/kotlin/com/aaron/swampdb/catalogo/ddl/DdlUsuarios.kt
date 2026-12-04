package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.fila
import com.aaron.swampdb.catalogo.filas
import com.aaron.swampdb.catalogo.int
import com.aaron.swampdb.catalogo.nombreCompleto
import com.aaron.swampdb.catalogo.q
import com.aaron.swampdb.catalogo.str
import java.sql.Connection

/*
 * CREATE USER, sus roles y sus permisos.
 *
 * En SQL Server hay dos niveles:
 *   LOGIN  autentica en el SERVIDOR (sys.server_principals)
 *   USER   da acceso a una BASE DE DATOS (sys.database_principals)
 * Se relacionan por la columna "sid" (security identifier).
 */

/** Usuarios que SQL Server crea solo en toda base de datos. */
private val USUARIOS_DEL_SISTEMA = setOf("dbo", "guest", "sys", "INFORMATION_SCHEMA")

fun ddlUsuario(con: Connection, principalId: Int): String {
    // "principal" = cualquier cosa a la que se le pueden dar permisos (usuario o rol)
    val usuario = con.fila(
        """
        SELECT dp.name, dp.type, dp.authentication_type_desc AS autenticacion, dp.default_schema_name,
               sp.name AS login, c.name AS certificado, ak.name AS llave
        FROM sys.database_principals dp
        LEFT JOIN sys.server_principals sp ON sp.sid = dp.sid
        LEFT JOIN sys.certificates c ON c.sid = dp.sid
        LEFT JOIN sys.asymmetric_keys ak ON ak.sid = dp.sid
        WHERE dp.principal_id = ?
        """,
        principalId,
    )
    val nombre = q(usuario.str("name"))
    if (usuario.str("name") in USUARIOS_DEL_SISTEMA) {
        return "-- $nombre es un usuario del sistema; SQL Server lo crea automaticamente."
    }

    val sentencias = mutableListOf<String>()
    sentencias.add(sentenciaCreateUser(usuario, nombre))
    sentencias.addAll(roles(con, principalId, nombre))
    sentencias.addAll(permisos(con, principalId, nombre))
    return sentencias.joinToString("\n")
}

/** El CREATE USER cambia segun la forma en que el usuario se autentica. */
private fun sentenciaCreateUser(usuario: Map<String, Any?>, nombre: String): String {
    val tipo = usuario.str("type")
    val autenticacion = usuario.str("autenticacion")
    val tieneEsquema = usuario["default_schema_name"] != null
    val esquema = "DEFAULT_SCHEMA = ${q(usuario.str("default_schema_name"))}"

    // C = creado a partir de un certificado, K = de una llave asimetrica
    if (tipo == "C") return "CREATE USER $nombre FOR CERTIFICATE ${q(usuario.str("certificado"))};"
    if (tipo == "K") return "CREATE USER $nombre FOR ASYMMETRIC KEY ${q(usuario.str("llave"))};"
    // E y X = usuarios y grupos de Microsoft Entra ID (la nube)
    if (tipo == "E" || tipo == "X") return "CREATE USER $nombre FROM EXTERNAL PROVIDER;"

    // Usuario contenido: tiene contrasena propia dentro de la base, sin login.
    if (autenticacion == "DATABASE") {
        val opcion = if (tieneEsquema) ", $esquema" else ""
        return "-- Cambia <contrasena>: SQL Server no permite leerla.\n" +
            "CREATE USER $nombre WITH PASSWORD = '<contrasena>'$opcion;"
    }

    var aviso = ""
    val origen = if (autenticacion == "NONE") {
        " WITHOUT LOGIN"
    } else if (usuario["login"] != null) {
        " FOR LOGIN ${q(usuario.str("login"))}"
    } else {
        // Sin permisos de servidor no se ve el login: se supone que se llama igual
        aviso = "-- Sin permiso para leer el login en sys.server_principals; se asume el mismo nombre.\n"
        " FOR LOGIN $nombre"
    }
    val opcion = if (tieneEsquema) " WITH $esquema" else ""
    return "${aviso}CREATE USER $nombre$origen$opcion;"
}

/** Un ALTER ROLE por cada rol del que el usuario es miembro. */
private fun roles(con: Connection, principalId: Int, usuario: String): List<String> {
    val roles = con.filas(
        """
        SELECT r.name FROM sys.database_role_members rm
        JOIN sys.database_principals r ON r.principal_id = rm.role_principal_id
        WHERE rm.member_principal_id = ?
        ORDER BY r.name
        """,
        principalId,
    )
    return roles.map { rol -> "ALTER ROLE ${q(rol.str("name"))} ADD MEMBER $usuario;" }
}

// Valores de la columna "class" de sys.database_permissions: sobre que se dio el permiso
private const val SOBRE_LA_BASE = 0
private const val SOBRE_UN_OBJETO = 1 // tambien columnas
private const val SOBRE_UN_ESQUEMA = 3

/** GRANT y DENY del usuario sobre la base, esquemas, objetos y columnas. */
private fun permisos(con: Connection, principalId: Int, usuario: String): List<String> {
    // major_id = el objeto o esquema; minor_id = la columna (0 si es todo el objeto).
    // state: G = GRANT, W = GRANT WITH GRANT OPTION, D = DENY.
    // El permiso CONNECT se excluye porque CREATE USER ya lo da.
    val filas = con.filas(
        """
        SELECT p.class, p.permission_name, p.state, s.name AS esquema, o.name AS objeto,
               os.name AS objeto_esquema, col.name AS columna
        FROM sys.database_permissions p
        LEFT JOIN sys.schemas s ON p.class = 3 AND s.schema_id = p.major_id
        LEFT JOIN sys.objects o ON p.class = 1 AND o.object_id = p.major_id
        LEFT JOIN sys.schemas os ON os.schema_id = o.schema_id
        LEFT JOIN sys.columns col ON p.class = 1 AND col.object_id = p.major_id AND col.column_id = p.minor_id
        WHERE p.grantee_principal_id = ? AND p.class IN (0, 1, 3)
          AND p.state IN ('G', 'W', 'D')
          AND NOT (p.class = 0 AND p.type = 'CO' AND p.state = 'G')
        ORDER BY p.class, p.major_id, p.permission_name
        """,
        principalId,
    )

    val sentencias = mutableListOf<String>()
    for (permiso in filas) {
        val clase = permiso.int("class")
        // Si no se encuentra el objeto en sys.objects no se puede escribir su nombre: se salta
        if (clase == SOBRE_UN_OBJETO && permiso["objeto"] == null) continue

        val sobre = when (clase) {
            SOBRE_LA_BASE -> ""
            SOBRE_UN_ESQUEMA -> " ON SCHEMA::${q(permiso.str("esquema"))}"
            else -> {
                val objeto = nombreCompleto(permiso.str("objeto_esquema"), permiso.str("objeto"))
                val columna = if (permiso["columna"] != null) " (${q(permiso.str("columna"))})" else ""
                " ON $objeto$columna"
            }
        }
        // state es char(1); trim() quita espacios sobrantes
        val estado = permiso.str("state").trim()
        val verbo = if (estado == "D") "DENY" else "GRANT"
        val conOpcion = if (estado == "W") " WITH GRANT OPTION" else ""
        sentencias.add("$verbo ${permiso.str("permission_name")}$sobre TO $usuario$conOpcion;")
    }
    return sentencias
}
