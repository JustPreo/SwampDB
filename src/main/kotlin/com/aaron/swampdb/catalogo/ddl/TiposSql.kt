package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.bool
import com.aaron.swampdb.catalogo.int
import com.aaron.swampdb.catalogo.nombreCompleto
import com.aaron.swampdb.catalogo.str

/**
 * Escribe un tipo de dato como se pone en un CREATE: varchar(50), nvarchar(MAX), decimal(10, 2)...
 *
 * El catalogo guarda el nombre del tipo y sus medidas por separado:
 *   max_length  tamano en BYTES (-1 significa MAX)
 *   precision   cantidad total de digitos
 *   scale       digitos despues del punto
 *
 * @param fila debe traer las columnas tipo, is_user_defined, tipo_esquema y las medidas que use el tipo
 */
fun tipoSql(fila: Map<String, Any?>): String {
    val tipo = fila.str("tipo")

    // Tipos creados con CREATE TYPE: se nombran con su esquema y sin tamano
    if (fila.bool("is_user_defined")) {
        return nombreCompleto(fila.str("tipo_esquema"), tipo)
    }

    return when (tipo) {
        // 1 byte por caracter: el tamano en bytes es el que se escribe
        "varchar", "char", "varbinary", "binary" -> "$tipo(${tamano(fila.int("max_length"), 1)})"
        // Unicode usa 2 bytes por caracter: nvarchar(50) guarda max_length = 100
        "nvarchar", "nchar" -> "$tipo(${tamano(fila.int("max_length"), 2)})"
        // "timestamp" es el nombre viejo de rowversion
        "timestamp" -> "rowversion"
        "decimal", "numeric" -> "$tipo(${fila.int("precision")}, ${fila.int("scale")})"
        "datetime2", "time", "datetimeoffset" -> "$tipo(${fila.int("scale")})"
        // 53 es la precision por defecto de float
        "float" -> if (fila.int("precision") == 53) tipo else "$tipo(${fila.int("precision")})"
        // El resto (int, bit, date, money...) no lleva medidas
        else -> tipo
    }
}

private fun tamano(bytes: Int, bytesPorCaracter: Int): String =
    if (bytes == -1) "MAX" else (bytes / bytesPorCaracter).toString()
