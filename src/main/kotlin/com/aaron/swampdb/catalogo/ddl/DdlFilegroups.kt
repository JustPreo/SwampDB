package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.bool
import com.aaron.swampdb.catalogo.fila
import com.aaron.swampdb.catalogo.filas
import com.aaron.swampdb.catalogo.int
import com.aaron.swampdb.catalogo.q
import com.aaron.swampdb.catalogo.str
import java.sql.Connection

/*
 * Filegroups: el equivalente de SQL Server a los tablespaces.
 *
 * Un filegroup es un grupo de archivos fisicos de UNA base de datos.
 * No existe CREATE TABLESPACE: primero se agrega el filegroup y luego sus archivos,
 * las dos cosas con ALTER DATABASE.
 *
 *   sys.filegroups      los grupos
 *   sys.database_files  los archivos de cada grupo
 */
fun ddlFilegroup(con: Connection, dataSpaceId: Int): String {
    val grupo = con.fila("SELECT name, type FROM sys.filegroups WHERE data_space_id = ?", dataSpaceId)
    val nombreGrupo = grupo.str("name")
    val base = q(con.fila("SELECT DB_NAME() AS base").str("base"))
    val archivos = con.filas(
        "SELECT name, physical_name, size, max_size, growth, is_percent_growth FROM sys.database_files WHERE data_space_id = ?",
        dataSpaceId,
    )

    // PRIMARY ya existe en toda base de datos: su DDL sale comentado, solo como informacion
    val esPrimary = nombreGrupo == "PRIMARY"
    val lineas = mutableListOf<String>()

    if (esPrimary) {
        lineas.add("-- El filegroup PRIMARY se crea junto con la base de datos (no se puede crear con ALTER).")
    } else {
        // Hay filegroups especiales: FD = FILESTREAM, FX = tablas en memoria
        val clausulaEspecial = when (grupo.str("type")) {
            "FD" -> " CONTAINS FILESTREAM"
            "FX" -> " CONTAINS MEMORY_OPTIMIZED_DATA"
            else -> ""
        }
        lineas.add("ALTER DATABASE $base ADD FILEGROUP ${q(nombreGrupo)}$clausulaEspecial;")
    }

    val comentario = if (esPrimary) "-- " else ""
    for (archivo in archivos) {
        lineas.add(
            "${comentario}ALTER DATABASE $base ADD FILE (${opcionesArchivo(archivo)}) TO FILEGROUP ${q(nombreGrupo)};",
        )
    }
    return lineas.joinToString("\n")
}

/** NAME, FILENAME, SIZE, MAXSIZE y FILEGROWTH de un archivo. */
private fun opcionesArchivo(archivo: Map<String, Any?>): String {
    // El catalogo mide en PAGINAS de 8 KB: por eso se multiplica por 8
    val tamano = "${archivo.int("size") * 8}KB"

    // -1 significa sin limite
    val maximo = if (archivo.int("max_size") == -1) "UNLIMITED" else "${archivo.int("max_size") * 8}KB"

    // El crecimiento puede ser en porcentaje o en paginas
    val crecimiento = if (archivo.bool("is_percent_growth")) {
        "${archivo.int("growth")}%"
    } else {
        "${archivo.int("growth") * 8}KB"
    }

    // En un texto de SQL la comilla simple se escapa duplicandola
    val ruta = archivo.str("physical_name").replace("'", "''")

    return "NAME = ${q(archivo.str("name"))}, FILENAME = '$ruta', SIZE = $tamano, " +
        "MAXSIZE = $maximo, FILEGROWTH = $crecimiento"
}
