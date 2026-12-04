package com.aaron.swampdb.conexiones

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.readValue
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Guarda las conexiones en archivos JSON, uno por cuenta: data/conexiones-<id de la cuenta>.json
 * Asi cada cuenta ve solo las suyas.
 *
 * - @Component: Spring crea UNA sola instancia y la comparte entre todos los usuarios.
 * - @Synchronized: solo una peticion a la vez usa el metodo, para que dos no escriban el archivo juntas.
 * - ObjectMapper: la libreria Jackson, que convierte objetos a JSON y JSON a objetos.
 * - @Value: toma la carpeta de application.properties (swampdb.data-dir).
 */
@Component
class PerfilRepositorio(
    private val json: ObjectMapper,
    @Value("\${swampdb.data-dir}") private val dataDir: String,
) {
    private fun archivo(cuentaId: String): Path = Path.of(dataDir, "conexiones-$cuentaId.json")

    /** Lee las conexiones de una cuenta. Si el archivo aun no existe, la lista esta vacia. */
    @Synchronized
    fun todos(cuentaId: String): List<Perfil> {
        val archivo = archivo(cuentaId)
        if (!Files.exists(archivo)) return emptyList()
        return json.readValue<List<Perfil>>(archivo.toFile())
    }

    fun buscar(cuentaId: String, id: String): Perfil {
        // find devuelve el primero que cumpla la condicion, o null
        return todos(cuentaId).find { perfil -> perfil.id == id }
            ?: throw NoSuchElementException("No existe la conexion $id")
    }

    /** Crea una conexion nueva o reemplaza la que tenga el mismo id. */
    @Synchronized
    fun guardar(cuentaId: String, perfil: Perfil): Perfil {
        // Las propiedades son inmutables (val): "copy" crea una copia cambiando el id
        val nuevo = if (perfil.id.isBlank()) perfil.copy(id = UUID.randomUUID().toString()) else perfil
        val lista = todos(cuentaId).filter { it.id != nuevo.id } + nuevo // "it" = cada elemento de la lista
        escribir(cuentaId, lista)
        return nuevo
    }

    @Synchronized
    fun borrar(cuentaId: String, id: String) {
        escribir(cuentaId, todos(cuentaId).filter { it.id != id })
    }

    /** Se usa al borrar una cuenta. */
    @Synchronized
    fun borrarTodas(cuentaId: String) {
        Files.deleteIfExists(archivo(cuentaId))
    }

    /** Versiones anteriores guardaban todo en conexiones.json: ese archivo pasa a esta cuenta. */
    @Synchronized
    fun adoptarAnteriores(cuentaId: String) {
        val anterior = Path.of(dataDir, "conexiones.json")
        if (Files.exists(anterior)) Files.move(anterior, archivo(cuentaId))
    }

    private fun escribir(cuentaId: String, lista: List<Perfil>) {
        val archivo = archivo(cuentaId)
        Files.createDirectories(archivo.parent)
        json.writerWithDefaultPrettyPrinter().writeValue(archivo.toFile(), lista)
    }
}
