package com.aaron.swampdb.catalogo

import org.springframework.stereotype.Component
import java.sql.Connection

/**
 * Lista los objetos de la base de datos (lo que se ve en el arbol de la izquierda).
 *
 * Usa SOLO las vistas de catalogo de SQL Server (sys.*). No se usa information_schema.
 * Casi todas se relacionan asi:
 *   object_id  numero unico de cada objeto de la base
 *   schema_id  esquema al que pertenece (su nombre esta en sys.schemas)
 *   is_ms_shipped = 1  objeto que trae SQL Server; se excluye
 */
@Component
class CatalogoSqlServer {

    fun listar(con: Connection, tipo: TipoObjeto): List<ObjetoBD> = when (tipo) {
        TipoObjeto.TABLA -> objetosDe(con, "sys.tables")
        TipoObjeto.VISTA -> objetosDe(con, "sys.views")
        TipoObjeto.PROCEDIMIENTO -> objetosDe(con, "sys.procedures")
        TipoObjeto.FUNCION -> funciones(con)
        TipoObjeto.SECUENCIA -> objetosDe(con, "sys.sequences")
        TipoObjeto.TRIGGER -> triggers(con)
        TipoObjeto.INDICE -> indices(con)
        TipoObjeto.TABLESPACE -> filegroups(con)
        TipoObjeto.USUARIO -> usuarios(con)
    }

    /** Nombres de las columnas de una tabla o vista (para la pantalla de crear vista). */
    fun columnas(con: Connection, objectId: Int): List<String> {
        val filas = con.filas("SELECT name FROM sys.columns WHERE object_id = ? ORDER BY column_id", objectId)
        return filas.map { fila -> fila.str("name") }
    }

    /**
     * Sirve para sys.tables, sys.views, sys.procedures y sys.sequences, que tienen las mismas
     * columnas basicas. El nombre de la vista se pega en el texto porque un "?" solo sirve para
     * valores, no para nombres. Es seguro: siempre es uno de los textos fijos de arriba.
     */
    private fun objetosDe(con: Connection, vista: String): List<ObjetoBD> {
        val filas = con.filas(
            """
            SELECT o.object_id, s.name AS esquema, o.name
            FROM $vista o JOIN sys.schemas s ON s.schema_id = o.schema_id
            WHERE o.is_ms_shipped = 0
            ORDER BY s.name, o.name
            """,
        )
        return filas.map { fila -> ObjetoBD(fila.str("object_id"), fila.str("esquema"), fila.str("name")) }
    }

    private fun funciones(con: Connection): List<ObjetoBD> {
        // Las funciones no tienen vista propia: estan en sys.objects, filtradas por tipo.
        //   FN = escalar, IF = de tabla en linea, TF = de tabla con varias sentencias
        //   FS y FT = escalares y de tabla hechas en .NET (CLR)
        val filas = con.filas(
            """
            SELECT o.object_id, s.name AS esquema, o.name, o.type_desc
            FROM sys.objects o JOIN sys.schemas s ON s.schema_id = o.schema_id
            WHERE o.type IN ('FN','IF','TF','FS','FT') AND o.is_ms_shipped = 0
            ORDER BY s.name, o.name
            """,
        )
        return filas.map { fila ->
            ObjetoBD(fila.str("object_id"), fila.str("esquema"), fila.str("name"), fila.str("type_desc"))
        }
    }

    private fun triggers(con: Connection): List<ObjetoBD> {
        // LEFT JOIN porque los triggers de base de datos no tienen tabla ni esquema
        val filas = con.filas(
            """
            SELECT t.object_id, s.name AS esquema, t.name, p.name AS tabla, t.is_disabled
            FROM sys.triggers t
            LEFT JOIN sys.objects p ON p.object_id = t.parent_id
            LEFT JOIN sys.schemas s ON s.schema_id = p.schema_id
            WHERE t.is_ms_shipped = 0
            ORDER BY s.name, t.name
            """,
        )
        return filas.map { fila ->
            var detalle = if (fila["tabla"] == null) "trigger de base de datos" else "en ${fila.str("tabla")}"
            if (fila.bool("is_disabled")) detalle += " (deshabilitado)"
            ObjetoBD(fila.str("object_id"), fila["esquema"]?.toString(), fila.str("name"), detalle)
        }
    }

    private fun indices(con: Connection): List<ObjetoBD> {
        // type IN ('U','V'): indices de tablas de usuario y de vistas indexadas.
        // i.type > 0 descarta el heap (tabla sin indice).
        val filas = con.filas(
            """
            SELECT i.object_id, i.index_id, s.name AS esquema, i.name, t.name AS tabla, i.type_desc
            FROM sys.indexes i
            JOIN sys.objects t ON t.object_id = i.object_id AND t.type IN ('U', 'V')
            JOIN sys.schemas s ON s.schema_id = t.schema_id
            WHERE i.type > 0 AND i.is_hypothetical = 0 AND t.is_ms_shipped = 0
            ORDER BY s.name, t.name, i.name
            """,
        )
        return filas.map { fila ->
            // El id lleva dos numeros: object_id.index_id
            val id = "${fila.str("object_id")}.${fila.str("index_id")}"
            val detalle = "${fila.str("tabla")} · ${fila.str("type_desc").lowercase()}"
            ObjetoBD(id, fila.str("esquema"), fila.str("name"), detalle)
        }
    }

    private fun filegroups(con: Connection): List<ObjetoBD> {
        val filas = con.filas(
            "SELECT data_space_id, name, type_desc, is_default FROM sys.filegroups ORDER BY data_space_id",
        )
        return filas.map { fila ->
            var detalle = fila.str("type_desc").lowercase()
            if (fila.bool("is_default")) detalle += " (default)"
            ObjetoBD(fila.str("data_space_id"), null, fila.str("name"), detalle)
        }
    }

    private fun usuarios(con: Connection): List<ObjetoBD> {
        // sys.database_principals tiene usuarios y roles; con "type" se dejan solo los usuarios:
        //   S = usuario SQL, U = usuario Windows, G = grupo Windows,
        //   E y X = Entra ID, C = de certificado, K = de llave asimetrica
        val filas = con.filas(
            """
            SELECT principal_id, name, type_desc, default_schema_name
            FROM sys.database_principals
            WHERE type IN ('S','U','G','E','X','C','K')
            ORDER BY name
            """,
        )
        return filas.map { fila ->
            ObjetoBD(fila.str("principal_id"), null, fila.str("name"), fila.str("type_desc").lowercase())
        }
    }
}
