package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.bool
import com.aaron.swampdb.catalogo.fila
import com.aaron.swampdb.catalogo.filas
import com.aaron.swampdb.catalogo.int
import com.aaron.swampdb.catalogo.nombreCompleto
import com.aaron.swampdb.catalogo.q
import com.aaron.swampdb.catalogo.str
import java.sql.Connection

/*
 * CREATE INDEX.
 *
 *   sys.indexes        una fila por indice (tipo, si es unico, filtro, opciones)
 *   sys.index_columns  las columnas de cada indice
 *
 * Un indice se identifica con DOS numeros: object_id (la tabla) e index_id (cual de sus indices).
 */

/** Columnas de un indice: las de la clave (ordenan el indice) y las de INCLUDE (solo acompanan). */
data class ColumnasIndice(val clave: List<String>, val incluidas: List<String>)

fun columnasDelIndice(con: Connection, objectId: Int, indexId: Int): ColumnasIndice {
    val columnas = con.filas(
        """
        SELECT c.name, ic.is_descending_key, ic.is_included_column, ic.key_ordinal
        FROM sys.index_columns ic
        JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE ic.object_id = ? AND ic.index_id = ?
        ORDER BY ic.key_ordinal, ic.index_column_id
        """,
        objectId, indexId,
    )

    val clave = mutableListOf<String>()
    val incluidas = mutableListOf<String>()
    for (columna in columnas) {
        val nombre = q(columna.str("name"))
        if (columna.bool("is_included_column")) {
            incluidas.add(nombre)
        } else if (columna.int("key_ordinal") > 0) {
            // key_ordinal es la posicion dentro de la clave. Si es 0, la columna
            // solo esta ahi por la particion y no es parte de la clave.
            val orden = if (columna.bool("is_descending_key")) " DESC" else " ASC"
            clave.add(nombre + orden)
        }
    }
    return ColumnasIndice(clave, incluidas)
}

/** Nombre de la columna por la que se reparten las filas en una tabla o indice particionado. */
fun columnaDeParticion(con: Connection, objectId: Int, indexId: Int): String {
    val columna = con.fila(
        """
        SELECT c.name FROM sys.index_columns ic
        JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE ic.object_id = ? AND ic.index_id = ? AND ic.partition_ordinal = 1
        """,
        objectId, indexId,
    )
    return q(columna.str("name"))
}

/**
 * Los CREATE INDEX de una tabla o vista, sin contar los que nacen de una
 * PRIMARY KEY o UNIQUE (esos ya van dentro del CREATE TABLE).
 */
fun ddlIndicesDe(con: Connection, objectId: Int): List<String> {
    // type = 0 es el heap (no es un indice real).
    // is_hypothetical marca indices de simulacion que crea el asistente de optimizacion.
    val indices = con.filas(
        """
        SELECT index_id FROM sys.indexes
        WHERE object_id = ? AND type > 0 AND is_hypothetical = 0
          AND is_primary_key = 0 AND is_unique_constraint = 0
        ORDER BY index_id
        """,
        objectId,
    )
    return indices.map { indice -> ddlIndice(con, objectId, indice.int("index_id")) }
}

/** Tipos de indice que la herramienta sabe reconstruir. */
private val TIPOS_SOPORTADOS = setOf(
    "CLUSTERED",
    "NONCLUSTERED",
    "CLUSTERED COLUMNSTORE",
    "NONCLUSTERED COLUMNSTORE",
)

fun ddlIndice(con: Connection, objectId: Int, indexId: Int): String {
    val indice = con.fila(
        """
        SELECT i.name, i.type_desc, i.is_unique, i.is_primary_key, i.is_unique_constraint,
               i.has_filter, i.filter_definition, i.fill_factor, i.ignore_dup_key, i.is_disabled,
               s.name AS esquema, o.name AS tabla, ds.name AS filegroup, ds.type AS tipo_espacio
        FROM sys.indexes i
        JOIN sys.objects o ON o.object_id = i.object_id
        JOIN sys.schemas s ON s.schema_id = o.schema_id
        LEFT JOIN sys.data_spaces ds ON ds.data_space_id = i.data_space_id
        WHERE i.object_id = ? AND i.index_id = ?
        """,
        objectId, indexId,
    )
    val tabla = nombreCompleto(indice.str("esquema"), indice.str("tabla"))
    val nombre = q(indice.str("name"))
    val tipo = indice.str("type_desc")
    val columnas = columnasDelIndice(con, objectId, indexId)
    val clave = columnas.clave.joinToString(", ")
    val incluidas = columnas.incluidas.joinToString(", ")
    // Un indice deshabilitado se crea normal y despues se deshabilita
    val deshabilitar = if (indice.bool("is_disabled")) "\n\nALTER INDEX $nombre ON $tabla DISABLE;" else ""

    // Caso especial: el indice de una PRIMARY KEY o UNIQUE no se crea con CREATE INDEX
    if (indice.bool("is_primary_key") || indice.bool("is_unique_constraint")) {
        val clase = if (indice.bool("is_primary_key")) "PRIMARY KEY" else "UNIQUE"
        return "-- Este indice pertenece a una restriccion $clase.\n" +
            "ALTER TABLE $tabla ADD CONSTRAINT $nombre $clase $tipo ($clave);$deshabilitar"
    }
    // XML, espaciales, hash...
    if (tipo !in TIPOS_SOPORTADOS) {
        return "-- Indice $nombre de tipo $tipo: la herramienta no reconstruye este tipo (ver README.md)."
    }

    var sql = "CREATE "
    if (indice.bool("is_unique")) sql += "UNIQUE "
    sql += "$tipo INDEX $nombre\n    ON $tabla"

    // Cada tipo escribe sus columnas de forma distinta
    if (tipo == "NONCLUSTERED COLUMNSTORE") {
        // En columnstore el catalogo marca todas sus columnas como "incluidas"
        sql += " ($incluidas)"
    } else if (tipo != "CLUSTERED COLUMNSTORE") { // CLUSTERED COLUMNSTORE abarca toda la tabla: no lista columnas
        sql += " ($clave)"
        if (columnas.incluidas.isNotEmpty()) sql += "\n    INCLUDE ($incluidas)"
    }

    // Indice filtrado: solo indexa las filas que cumplen la condicion
    if (indice.bool("has_filter")) sql += "\n    WHERE ${indice.str("filter_definition")}"

    val opciones = mutableListOf<String>()
    // FILLFACTOR: que tan llenas se dejan las paginas (0 = valor por defecto)
    if (indice.int("fill_factor") > 0) opciones.add("FILLFACTOR = ${indice.int("fill_factor")}")
    if (indice.bool("ignore_dup_key")) opciones.add("IGNORE_DUP_KEY = ON")
    if (opciones.isNotEmpty()) sql += "\n    WITH (${opciones.joinToString(", ")})"

    if (indice["filegroup"] != null) {
        sql += "\n    ON ${q(indice.str("filegroup"))}"
        if (indice.str("tipo_espacio") == "PS") sql += "(${columnaDeParticion(con, objectId, indexId)})"
    }

    return "$sql;$deshabilitar"
}
