package com.aaron.swampdb.sql

/*
 * Separa un script en LOTES usando las lineas "GO".
 *
 * GO no es una instruccion de SQL: SQL Server no la entiende. La usan las herramientas
 * cliente (como SSMS) para saber donde termina un lote y empieza otro. Cada lote se
 * manda por separado. Hace falta porque, por ejemplo, CREATE VIEW debe ir solo en su lote.
 *
 * La dificultad: un "GO" escrito dentro de un texto o de un comentario NO separa.
 * Por eso se recorre el script recordando si estamos dentro de algo.
 */

// Una linea que solo dice GO (con ; o un comentario -- opcionales)
private val LINEA_GO = Regex("""\s*GO\s*;?\s*(--.*)?""", RegexOption.IGNORE_CASE)

/** Recuerda, de una linea a la siguiente, si quedo abierto un texto o un comentario. */
private class EstadoLectura {
    // El caracter que falta para cerrar: ' o " o ]   (null = no hay nada abierto)
    private var cierrePendiente: Char? = null

    // Cuantos /* siguen abiertos. Es un contador porque T-SQL permite comentarios anidados.
    private var comentariosAbiertos = 0

    /** true si estamos en codigo normal: ahi si se puede separar con GO. */
    fun enCodigoNormal(): Boolean = cierrePendiente == null && comentariosAbiertos == 0

    /** Recorre la linea caracter por caracter y actualiza el estado. */
    fun leer(linea: String) {
        var i = 0
        while (i < linea.length) {
            val actual = linea[i]
            val siguiente = if (i + 1 < linea.length) linea[i + 1] else ' '
            val par = "$actual$siguiente" // para reconocer simbolos de dos caracteres

            if (comentariosAbiertos > 0) {
                // Dentro de un comentario solo importa que se cierre o que se abra otro
                if (par == "*/") {
                    comentariosAbiertos--
                    i++ // se consumen dos caracteres
                } else if (par == "/*") {
                    comentariosAbiertos++
                    i++
                }
            } else if (cierrePendiente != null) {
                // Dentro de un texto o identificador solo importa su cierre.
                // Una comilla duplicada ('') cierra y vuelve a abrir: el resultado es el mismo.
                if (actual == cierrePendiente) cierrePendiente = null
            } else if (par == "--") {
                return // comentario de linea: el resto de la linea no cuenta
            } else if (par == "/*") {
                comentariosAbiertos++
                i++
            } else if (actual == '\'' || actual == '"') {
                cierrePendiente = actual
            } else if (actual == '[') {
                cierrePendiente = ']'
            }
            i++
        }
    }
}

fun separarLotes(script: String): List<String> {
    val lotes = mutableListOf<String>()
    val loteActual = StringBuilder() // texto que se va acumulando
    val estado = EstadoLectura()

    for (linea in script.lines()) {
        if (estado.enCodigoNormal() && LINEA_GO.matches(linea)) {
            // Termina el lote; la linea GO no se guarda
            lotes.add(loteActual.toString())
            loteActual.clear()
        } else {
            loteActual.appendLine(linea)
            estado.leer(linea)
        }
    }
    lotes.add(loteActual.toString()) // el ultimo lote no necesita GO

    // Se quitan los lotes vacios
    return lotes.map { it.trim() }.filter { it.isNotEmpty() }
}
