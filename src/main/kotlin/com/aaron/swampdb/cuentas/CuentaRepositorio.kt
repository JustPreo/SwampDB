package com.aaron.swampdb.cuentas

import jakarta.annotation.PostConstruct
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.readValue
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

private const val MINIMO_PASSWORD = 8

/**
 * Las cuentas de SwampDB, guardadas en data/usuarios.json.
 * Funciona igual que PerfilRepositorio: leer el archivo, cambiar la lista y volver a escribirlo.
 */
@Component
class CuentaRepositorio(
    private val json: ObjectMapper,
    @Value("\${swampdb.data-dir}") dataDir: String,
    @Value("\${swampdb.admin.usuario}") private val adminUsuario: String,
    @Value("\${swampdb.admin.password}") private val adminPassword: String,
) {
    private val archivo: Path = Path.of(dataDir, "usuarios.json")

    /**
     * @PostConstruct: se ejecuta una vez al arrancar. Si se definieron las variables
     * SWAMPDB_ADMIN_USUARIO y SWAMPDB_ADMIN_PASSWORD y no hay cuentas, crea el administrador.
     */
    @PostConstruct
    fun crearAdminInicial() {
        if (adminUsuario.isNotBlank() && adminPassword.isNotBlank() && todas().isEmpty()) {
            crear(adminUsuario, adminPassword, admin = true)
        }
    }

    @Synchronized
    fun todas(): List<Cuenta> {
        if (!Files.exists(archivo)) return emptyList()
        return json.readValue<List<Cuenta>>(archivo.toFile())
    }

    fun porId(id: String): Cuenta? = todas().find { it.id == id }

    /** La cuenta si el usuario y la contrasena son correctos; si no, null. */
    fun autenticar(usuario: String, password: String): Cuenta? {
        val cuenta = todas().find { it.usuario.equals(usuario.trim(), ignoreCase = true) } ?: return null
        return if (coincide(password, cuenta.hash)) cuenta else null
    }

    @Synchronized
    fun crear(usuario: String, password: String, admin: Boolean): Cuenta {
        val nombre = usuario.trim()
        require(nombre.isNotEmpty()) { "Falta el nombre de usuario" }
        require(todas().none { it.usuario.equals(nombre, ignoreCase = true) }) { "Ya existe la cuenta $nombre" }
        validar(password)
        val cuenta = Cuenta(UUID.randomUUID().toString(), nombre, admin, hashear(password))
        escribir(todas() + cuenta)
        return cuenta
    }

    /** El primer administrador, creado desde la pagina. Solo funciona si no hay ninguna cuenta. */
    @Synchronized
    fun crearPrimera(usuario: String, password: String): Cuenta {
        check(todas().isEmpty()) { "SwampDB ya esta configurado" }
        return crear(usuario, password, admin = true)
    }

    @Synchronized
    fun cambiarPassword(id: String, nueva: String) {
        validar(nueva)
        escribir(todas().map { if (it.id == id) it.copy(hash = hashear(nueva)) else it })
    }

    @Synchronized
    fun borrar(id: String) {
        escribir(todas().filter { it.id != id })
    }

    private fun validar(password: String) {
        require(password.length >= MINIMO_PASSWORD) { "La contrasena debe tener al menos $MINIMO_PASSWORD caracteres" }
    }

    private fun escribir(lista: List<Cuenta>) {
        Files.createDirectories(archivo.parent)
        json.writerWithDefaultPrettyPrinter().writeValue(archivo.toFile(), lista)
    }
}
