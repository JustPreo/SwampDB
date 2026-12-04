package com.aaron.swampdb.web

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.sql.SQLException

/**
 * Atrapa los errores de TODOS los endpoints en un solo lugar.
 * En vez de un error 500 generico, el navegador recibe un 400 con el mensaje:
 *   { "error": "Login failed for user 'sa'." }
 */
@RestControllerAdvice
class ManejoErrores {
    @ExceptionHandler(
        SQLException::class, // error de SQL Server
        IllegalStateException::class, // no hay sesion abierta
        NoSuchElementException::class, // no existe la conexion o el objeto
        IllegalArgumentException::class, // dato invalido (por ejemplo ';' en el host)
    )
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun manejar(e: Exception): RespuestaError = RespuestaError(e.message ?: e.javaClass.simpleName)
}
