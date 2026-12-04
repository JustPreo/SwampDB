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
 * CREATE TABLE.
 *
 * SQL Server NO guarda el texto del CREATE TABLE. Hay que armarlo por piezas:
 *   1. columnas            (sys.columns y vistas relacionadas)
 *   2. PRIMARY KEY, UNIQUE (sys.key_constraints)
 *   3. FOREIGN KEY         (sys.foreign_keys)
 *   4. CHECK               (sys.check_constraints)
 *   5. filegroup           (en que grupo de archivos se guarda)
 *   6. indices             (ver DdlIndices.kt)
 */

/** Una restriccion de la tabla: la linea que va dentro del CREATE TABLE. */
private data class Restriccion(
    val nombre: String,
    val linea: String,
    val deshabilitada: Boolean = false,
)

fun ddlTabla(con: Connection, objectId: Int): String {
    // Los datos de una tabla viven en el indice 0 (heap: tabla sin indice clustered)
    // o en el indice 1 (indice clustered). Ese indice dice en que filegroup esta.
    val tabla = con.fila(
        """
        SELECT s.name AS esquema, t.name, ds.name AS filegroup, ds.type AS tipo_espacio, i.index_id
        FROM sys.tables t
        JOIN sys.schemas s ON s.schema_id = t.schema_id
        LEFT JOIN sys.indexes i ON i.object_id = t.object_id AND i.index_id IN (0, 1)
        LEFT JOIN sys.data_spaces ds ON ds.data_space_id = i.data_space_id
        WHERE t.object_id = ?
        """,
        objectId,
    )
    val nombre = nombreCompleto(tabla.str("esquema"), tabla.str("name"))

    val restricciones = mutableListOf<Restriccion>()
    restricciones.addAll(llavesPrimariasYUnicas(con, objectId))
    restricciones.addAll(llavesForaneas(con, objectId))
    restricciones.addAll(restriccionesCheck(con, objectId))

    // Lo que va entre parentesis: primero las columnas y luego las restricciones
    val lineas = mutableListOf<String>()
    lineas.addAll(columnas(con, objectId))
    for (restriccion in restricciones) {
        lineas.add(restriccion.linea)
    }
    val cuerpo = lineas.joinToString(",\n")
    val ubicacion = clausulaOn(con, objectId, tabla)

    val sentencias = mutableListOf<String>()
    sentencias.add("CREATE TABLE $nombre (\n$cuerpo\n)$ubicacion;")
    // CREATE TABLE no puede crear una restriccion deshabilitada: se deshabilita despues
    for (restriccion in restricciones) {
        if (restriccion.deshabilitada) {
            sentencias.add("ALTER TABLE $nombre NOCHECK CONSTRAINT ${q(restriccion.nombre)};")
        }
    }
    sentencias.addAll(ddlIndicesDe(con, objectId))
    return sentencias.joinToString("\n\n")
}

/** Clausula final "ON [filegroup]". */
private fun clausulaOn(con: Connection, objectId: Int, tabla: Map<String, Any?>): String {
    if (tabla["filegroup"] == null) return ""
    val destino = q(tabla.str("filegroup"))

    // tipo_espacio "PS" = partition scheme: la tabla esta particionada
    // y hay que indicar por cual columna: ON esquema_particion([columna])
    if (tabla.str("tipo_espacio") == "PS") {
        val columna = columnaDeParticion(con, objectId, tabla.int("index_id"))
        return " ON $destino($columna)"
    }
    return " ON $destino"
}

// ---------- 1. Columnas ----------

private fun columnas(con: Connection, objectId: Int): List<String> {
    // Vistas usadas:
    //   sys.columns             una fila por columna
    //   sys.types               nombre del tipo de dato
    //   sys.identity_columns    semilla e incremento de IDENTITY
    //   sys.default_constraints valor DEFAULT
    //   sys.computed_columns    formula de las columnas calculadas
    // "intercalacion" (COLLATE) solo viene con valor si es distinta a la de la base.
    val filas = con.filas(
        """
        SELECT c.name, ty.name AS tipo, ty.is_user_defined, ts.name AS tipo_esquema,
               c.max_length, c.precision, c.scale, c.is_nullable,
               CASE WHEN c.collation_name <> CAST(DATABASEPROPERTYEX(DB_NAME(), 'Collation') AS sysname)
                    THEN c.collation_name END AS intercalacion,
               c.is_identity, ic.seed_value, ic.increment_value,
               dc.name AS default_nombre, dc.definition AS default_def,
               cc.definition AS calculada, cc.is_persisted
        FROM sys.columns c
        JOIN sys.types ty ON ty.user_type_id = c.user_type_id
        JOIN sys.schemas ts ON ts.schema_id = ty.schema_id
        LEFT JOIN sys.identity_columns ic ON ic.object_id = c.object_id AND ic.column_id = c.column_id
        LEFT JOIN sys.default_constraints dc ON dc.object_id = c.default_object_id
        LEFT JOIN sys.computed_columns cc ON cc.object_id = c.object_id AND cc.column_id = c.column_id
        WHERE c.object_id = ?
        ORDER BY c.column_id
        """,
        objectId,
    )
    // "map" transforma cada fila en una linea de texto
    return filas.map { columna -> lineaColumna(columna) }
}

/** Arma una linea como:  [id] int IDENTITY(1, 1) NOT NULL */
private fun lineaColumna(columna: Map<String, Any?>): String {
    var linea = "    ${q(columna.str("name"))} "

    // Columna calculada: no lleva tipo ni NULL, solo la formula
    if (columna["calculada"] != null) {
        linea += "AS ${columna.str("calculada")}"
        if (columna.bool("is_persisted")) linea += " PERSISTED" // el resultado se guarda en disco
        return linea
    }

    linea += tipoSql(columna)
    // Los tipos propios (CREATE TYPE) no aceptan COLLATE
    if (columna["intercalacion"] != null && !columna.bool("is_user_defined")) {
        linea += " COLLATE ${columna.str("intercalacion")}"
    }
    if (columna.bool("is_identity")) {
        linea += " IDENTITY(${columna.str("seed_value")}, ${columna.str("increment_value")})"
    }
    linea += if (columna.bool("is_nullable")) " NULL" else " NOT NULL"
    if (columna["default_def"] != null) {
        linea += " CONSTRAINT ${q(columna.str("default_nombre"))} DEFAULT ${columna.str("default_def")}"
    }
    return linea
}

// ---------- 2. PRIMARY KEY y UNIQUE ----------

private fun llavesPrimariasYUnicas(con: Connection, objectId: Int): List<Restriccion> {
    // SQL Server crea un indice por cada PK o UNIQUE; las columnas de la llave
    // son las columnas de ese indice (unique_index_id).
    val llaves = con.filas(
        """
        SELECT kc.name, kc.type, i.type_desc, i.index_id
        FROM sys.key_constraints kc
        JOIN sys.indexes i ON i.object_id = kc.parent_object_id AND i.index_id = kc.unique_index_id
        WHERE kc.parent_object_id = ?
        ORDER BY kc.type
        """,
        objectId,
    )
    return llaves.map { llave ->
        val columnas = columnasDelIndice(con, objectId, llave.int("index_id")).clave.joinToString(", ")
        val clase = if (llave.str("type") == "PK") "PRIMARY KEY" else "UNIQUE"
        val nombre = llave.str("name")
        // type_desc es CLUSTERED o NONCLUSTERED
        Restriccion(nombre, "    CONSTRAINT ${q(nombre)} $clase ${llave.str("type_desc")} ($columnas)")
    }
}

// ---------- 3. FOREIGN KEY ----------

private fun llavesForaneas(con: Connection, objectId: Int): List<Restriccion> {
    // "r" = referenciada: la tabla a la que apunta la llave
    val llaves = con.filas(
        """
        SELECT fk.object_id, fk.name, fk.is_disabled, rs.name AS ref_esquema, rt.name AS ref_tabla,
               fk.delete_referential_action_desc AS on_delete, fk.update_referential_action_desc AS on_update
        FROM sys.foreign_keys fk
        JOIN sys.tables rt ON rt.object_id = fk.referenced_object_id
        JOIN sys.schemas rs ON rs.schema_id = rt.schema_id
        WHERE fk.parent_object_id = ?
        """,
        objectId,
    )
    return llaves.map { llave ->
        Restriccion(llave.str("name"), lineaLlaveForanea(con, llave), llave.bool("is_disabled"))
    }
}

private fun lineaLlaveForanea(con: Connection, llave: Map<String, Any?>): String {
    // Una llave puede tener varias columnas: cada fila es un par (columna local, columna referenciada)
    val pares = con.filas(
        """
        SELECT pc.name AS col, rc.name AS ref_col
        FROM sys.foreign_key_columns fkc
        JOIN sys.columns pc ON pc.object_id = fkc.parent_object_id AND pc.column_id = fkc.parent_column_id
        JOIN sys.columns rc ON rc.object_id = fkc.referenced_object_id AND rc.column_id = fkc.referenced_column_id
        WHERE fkc.constraint_object_id = ?
        ORDER BY fkc.constraint_column_id
        """,
        llave.int("object_id"),
    )
    val locales = pares.joinToString(", ") { par -> q(par.str("col")) }
    val referenciadas = pares.joinToString(", ") { par -> q(par.str("ref_col")) }
    val tablaReferenciada = nombreCompleto(llave.str("ref_esquema"), llave.str("ref_tabla"))

    var linea = "    CONSTRAINT ${q(llave.str("name"))} FOREIGN KEY ($locales)" +
        " REFERENCES $tablaReferenciada ($referenciadas)"

    // El catalogo dice "SET_NULL" y en SQL se escribe "SET NULL". NO_ACTION es lo normal y se omite.
    val alBorrar = llave.str("on_delete")
    val alActualizar = llave.str("on_update")
    if (alBorrar != "NO_ACTION") linea += " ON DELETE ${alBorrar.replace('_', ' ')}"
    if (alActualizar != "NO_ACTION") linea += " ON UPDATE ${alActualizar.replace('_', ' ')}"
    return linea
}

// ---------- 4. CHECK ----------

private fun restriccionesCheck(con: Connection, objectId: Int): List<Restriccion> {
    val checks = con.filas(
        "SELECT name, definition, is_disabled FROM sys.check_constraints WHERE parent_object_id = ?",
        objectId,
    )
    return checks.map { check ->
        val nombre = check.str("name")
        val linea = "    CONSTRAINT ${q(nombre)} CHECK ${check.str("definition")}"
        Restriccion(nombre, linea, check.bool("is_disabled"))
    }
}
