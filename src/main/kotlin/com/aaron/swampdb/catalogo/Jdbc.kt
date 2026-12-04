package com.aaron.swampdb.catalogo

import java.sql.Connection

/*
 * Utilidades para consultar la base de datos con JDBC (la API de Java para bases de datos).
 *
 * Todas son "funciones de extension": al escribir fun Connection.filas(...)
 * se pueden llamar como si fueran metodos de la conexion: con.filas(...)
 */

/**
 * Ejecuta un SELECT y devuelve las filas. Cada fila es un mapa: nombre de columna -> valor.
 *
 * Los "?" del SQL se reemplazan por los valores de params, en orden. Esto es una consulta
 * parametrizada: el valor nunca se pega dentro del texto, asi que no hay inyeccion de SQL.
 *
 * "use" cierra el recurso al terminar, incluso si hay un error.
 */
fun Connection.filas(sql: String, vararg params: Any?): List<Map<String, Any?>> {
    prepareStatement(sql).use { sentencia ->
        // En JDBC los parametros se numeran desde 1
        for ((posicion, valor) in params.withIndex()) {
            sentencia.setObject(posicion + 1, valor)
        }
        sentencia.executeQuery().use { resultado ->
            val metadatos = resultado.metaData
            val columnas = (1..metadatos.columnCount).map { metadatos.getColumnLabel(it) }

            val filas = mutableListOf<Map<String, Any?>>()
            while (resultado.next()) { // avanza a la siguiente fila; false cuando ya no hay
                // associateWith crea el mapa: para cada columna, su valor en la fila actual
                filas.add(columnas.associateWith { columna -> resultado.getObject(columna) })
            }
            return filas
        }
    }
}

/** Como filas(), pero para consultas que deben devolver una fila. Si no hay ninguna, es un error. */
fun Connection.fila(sql: String, vararg params: Any?): Map<String, Any?> {
    // "?:" significa: si lo de la izquierda es null, usa lo de la derecha
    return filas(sql, *params).firstOrNull() ?: throw NoSuchElementException("Objeto no encontrado")
}

/**
 * Pone un nombre entre corchetes: clientes -> [clientes]
 * Asi funcionan nombres con espacios o palabras reservadas. Un "]" dentro del nombre se duplica.
 */
fun q(nombre: String?): String = "[" + (nombre ?: "").replace("]", "]]") + "]"

/** [esquema].[nombre] */
fun nombreCompleto(esquema: String, nombre: String): String = "${q(esquema)}.${q(nombre)}"

// Atajos para leer una columna de una fila con el tipo correcto

/** Texto. Si el valor es NULL devuelve "". */
fun Map<String, Any?>.str(columna: String): String = this[columna]?.toString() ?: ""

/** Numero entero. La columna NO puede ser NULL. */
fun Map<String, Any?>.int(columna: String): Int = (this[columna] as Number).toInt()

/** Verdadero o falso (tipo bit de SQL Server). NULL cuenta como falso. */
fun Map<String, Any?>.bool(columna: String): Boolean = this[columna] == true
