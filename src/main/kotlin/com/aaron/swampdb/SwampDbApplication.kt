package com.aaron.swampdb

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/**
 * Punto de entrada del programa.
 *
 * @SpringBootApplication hace que Spring busque en este paquete (y sus carpetas) las clases
 * marcadas con @Component o @RestController, las cree y las conecte entre si.
 */
@SpringBootApplication
class SwampDbApplication

/** Arranca el servidor web (por defecto en el puerto 8080). */
fun main(args: Array<String>) {
    runApplication<SwampDbApplication>(*args)
}
