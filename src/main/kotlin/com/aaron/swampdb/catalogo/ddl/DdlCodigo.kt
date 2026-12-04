package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.bool
import com.aaron.swampdb.catalogo.fila
import com.aaron.swampdb.catalogo.filas
import com.aaron.swampdb.catalogo.nombreCompleto
import com.aaron.swampdb.catalogo.q
import com.aaron.swampdb.catalogo.str
import java.sql.Connection

/*
 * Objetos que se escriben con codigo: vistas, procedimientos, funciones y triggers.
 *
 * Con estos no hay que reconstruir nada: SQL Server guarda el texto original
 * del CREATE en la vista de catalogo sys.sql_modules, columna "definition".
 */

/** Devuelve el texto original de un procedimiento, funcion, vista o trigger. */
fun ddlCodigo(con: Connection, objectId: Int): String {
    val filas = con.filas("SELECT definition FROM sys.sql_modules WHERE object_id = ?", objectId)

    // Caso 1: no hay fila. Es un objeto CLR (hecho en .NET), no tiene codigo T-SQL.
    if (filas.isEmpty()) {
        return "-- El objeto no tiene codigo T-SQL (es un objeto CLR, compilado en un assembly)."
    }

    // Caso 2: hay fila pero el texto viene en NULL. Esta cifrado o falta permiso.
    val definicion = filas[0]["definition"]
    if (definicion == null) {
        return "-- No se puede leer la definicion: el objeto esta cifrado (WITH ENCRYPTION)\n" +
            "-- o el usuario no tiene el permiso VIEW DEFINITION."
    }

    // Caso 3: lo normal.
    return definicion.toString().trim()
}

/**
 * El CREATE VIEW y, si es una vista indexada, tambien el CREATE de sus indices.
 * CREATE VIEW debe ser la unica sentencia de su lote, por eso se separan con GO.
 */
fun ddlVista(con: Connection, objectId: Int): String {
    val partes = mutableListOf<String>()
    partes.add(ddlCodigo(con, objectId))
    partes.addAll(ddlIndicesDe(con, objectId))
    return partes.joinToString("\nGO\n\n")
}

/**
 * El CREATE TRIGGER. Si el trigger esta deshabilitado se agrega el DISABLE,
 * porque ese estado no forma parte del texto original.
 */
fun ddlTrigger(con: Connection, objectId: Int): String {
    // Hay dos clases de trigger:
    //   - de tabla o vista: tiene "padre" (parent_id) y pertenece a un esquema
    //   - de base de datos: no tiene ni padre ni esquema
    // Por eso se usan LEFT JOIN: en el segundo caso esas columnas llegan en NULL.
    val trigger = con.fila(
        """
        SELECT t.name, t.is_disabled, ts.name AS esquema, p.name AS tabla, ps.name AS tabla_esquema
        FROM sys.triggers t
        LEFT JOIN sys.objects o ON o.object_id = t.object_id
        LEFT JOIN sys.schemas ts ON ts.schema_id = o.schema_id
        LEFT JOIN sys.objects p ON p.object_id = t.parent_id
        LEFT JOIN sys.schemas ps ON ps.schema_id = p.schema_id
        WHERE t.object_id = ?
        """,
        objectId,
    )
    val codigo = ddlCodigo(con, objectId)
    if (!trigger.bool("is_disabled")) {
        return codigo
    }

    val nombre = if (trigger["esquema"] == null) {
        q(trigger.str("name"))
    } else {
        nombreCompleto(trigger.str("esquema"), trigger.str("name"))
    }
    val sobre = if (trigger["tabla"] == null) {
        "DATABASE"
    } else {
        nombreCompleto(trigger.str("tabla_esquema"), trigger.str("tabla"))
    }
    return "$codigo\nGO\n\nDISABLE TRIGGER $nombre ON $sobre;"
}
