package com.aaron.swampdb.sql

/**
 * Resultado de UNA sentencia. Puede ser de dos clases:
 *   - una tabla (SELECT): usa columnas, filas y truncado
 *   - un conteo (INSERT, UPDATE, DELETE): usa filasAfectadas
 */
data class Resultado(
    val columnas: List<String> = emptyList(),
    val filas: List<List<Any?>> = emptyList(),
    val truncado: Boolean = false, // true si habia mas filas de las que se muestran
    val filasAfectadas: Int? = null,
)

/** Respuesta completa de ejecutar un script. */
data class RespuestaScript(
    val resultados: List<Resultado>,
    val mensajes: List<String>, // salida de PRINT y avisos
    val error: String? = null, // null si todo salio bien
)
