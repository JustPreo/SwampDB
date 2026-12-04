package com.aaron.swampdb.sql

import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement

/**
 * Ejecuta lo que el usuario escribe en el editor SQL:
 * separa el script en lotes (ver SeparadorLotes.kt) y los ejecuta en orden.
 */
@Component
class EjecutorSql {
    // Para no llenar la memoria del servidor ni trabar el navegador
    private val limiteFilas = 1000

    fun ejecutar(con: Connection, script: String): RespuestaScript {
        val lotes = separarLotes(script)
        val resultados = mutableListOf<Resultado>()
        val mensajes = mutableListOf<String>()

        for ((indice, lote) in lotes.withIndex()) {
            try {
                ejecutarLote(con, lote, resultados, mensajes)
            } catch (e: SQLException) {
                // Se detiene aqui, pero se devuelve lo que ya se habia obtenido
                return RespuestaScript(resultados, mensajes, "Lote ${indice + 1}: ${e.message}")
            }
        }
        if (lotes.isEmpty()) mensajes.add("No hay nada que ejecutar.")
        return RespuestaScript(resultados, mensajes)
    }

    /**
     * Un lote puede producir VARIOS resultados (por ejemplo dos SELECT y un UPDATE).
     * Se agregan a las listas "resultados" y "mensajes".
     */
    private fun ejecutarLote(
        con: Connection,
        lote: String,
        resultados: MutableList<Resultado>,
        mensajes: MutableList<String>,
    ) {
        con.createStatement().use { sentencia ->
            // execute() sirve para cualquier SQL. Devuelve true si lo primero es una tabla.
            var esTabla = sentencia.execute(lote)
            while (true) {
                if (esTabla) {
                    sentencia.resultSet.use { tabla -> resultados.add(leerTabla(tabla)) }
                } else {
                    val afectadas = sentencia.updateCount
                    if (afectadas == -1) break // -1 y no es tabla: ya no quedan resultados
                    resultados.add(Resultado(filasAfectadas = afectadas))
                }
                esTabla = sentencia.moreResults // avanza al siguiente resultado
            }
            mensajes.addAll(leerAvisos(sentencia))
        }
    }

    private fun leerTabla(tabla: ResultSet): Resultado {
        // metaData describe el resultado: cuantas columnas tiene y como se llaman
        val metadatos = tabla.metaData
        val posiciones = 1..metadatos.columnCount // en JDBC las columnas se numeran desde 1
        val columnas = posiciones.map { metadatos.getColumnLabel(it) }

        val filas = mutableListOf<List<Any?>>()
        var truncado = false
        while (tabla.next()) {
            if (filas.size == limiteFilas) {
                truncado = true
                break
            }
            filas.add(posiciones.map { aValorJson(tabla.getObject(it)) })
        }
        return Resultado(columnas, filas, truncado)
    }

    /** Los mensajes de PRINT y de RAISERROR de baja severidad llegan como "warnings" encadenados. */
    private fun leerAvisos(sentencia: Statement): List<String> {
        val avisos = mutableListOf<String>()
        var aviso = sentencia.warnings
        while (aviso != null) {
            avisos.add(aviso.message ?: "")
            aviso = aviso.nextWarning
        }
        return avisos
    }

    /** Convierte un valor de la base a algo que se pueda mandar como JSON. */
    private fun aValorJson(valor: Any?): Any? = when (valor) {
        // JavaScript pierde precision con numeros grandes: bigint y decimal viajan como texto
        is Long -> valor.toString()
        is BigDecimal -> valor.toPlainString()
        // Estos JSON ya los entiende
        null, is String, is Number, is Boolean -> valor
        // Binarios: en hexadecimal, recortado a 200 caracteres
        is ByteArray -> "0x" + valor.joinToString("") { byte -> "%02X".format(byte) }.take(200)
        // Fechas y demas: su forma de texto
        else -> valor.toString()
    }
}
