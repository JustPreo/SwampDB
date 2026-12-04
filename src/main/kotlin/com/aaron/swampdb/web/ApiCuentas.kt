package com.aaron.swampdb.web

import com.aaron.swampdb.conexiones.PerfilRepositorio
import com.aaron.swampdb.cuentas.Cuenta
import com.aaron.swampdb.cuentas.CuentaRepositorio
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.SessionAttribute

/**
 * Endpoints de las cuentas de SwampDB: primer arranque, entrar, salir y administrar usuarios.
 * Quien puede llamar a cada uno lo decide ControlAcceso.
 */
@RestController
@RequestMapping("/api")
class ApiCuentas(
    private val cuentas: CuentaRepositorio,
    private val perfiles: PerfilRepositorio,
) {
    /** Lo primero que pide la pagina: hay que configurar, iniciar sesion o ya se entro? */
    @GetMapping("/auth/estado")
    fun estado(request: HttpServletRequest): EstadoAcceso {
        val id = request.getSession(false)?.getAttribute(CUENTA) as String?
        val cuenta = id?.let { cuentas.porId(it) }
        return EstadoAcceso(configurado = cuentas.todas().isNotEmpty(), cuenta = cuenta?.let { vista(it) })
    }

    /** Primer arranque: crea el administrador y entra con el. */
    @PostMapping("/auth/configurar")
    fun configurar(@RequestBody datos: Credenciales, request: HttpServletRequest): CuentaVista {
        val cuenta = cuentas.crearPrimera(datos.usuario, datos.password)
        // Conexiones guardadas antes de que existieran las cuentas: pasan al administrador
        perfiles.adoptarAnteriores(cuenta.id)
        return entrar(cuenta, request)
    }

    @PostMapping("/auth/login")
    fun login(@RequestBody datos: Credenciales, request: HttpServletRequest): CuentaVista {
        val cuenta = cuentas.autenticar(datos.usuario, datos.password)
            // El mismo mensaje si falla el usuario o la contrasena: no se revela cuales existen
            ?: throw IllegalArgumentException("Usuario o contrasena incorrectos")
        return entrar(cuenta, request)
    }

    /** Al invalidar la sesion tambien se cierran sus conexiones a SQL Server. */
    @PostMapping("/auth/salir")
    fun salir(request: HttpServletRequest) {
        request.getSession(false)?.invalidate()
    }

    @PostMapping("/auth/password")
    fun cambiarPassword(@SessionAttribute(CUENTA) cuentaId: String, @RequestBody cambio: CambioPassword) {
        val cuenta = cuentas.porId(cuentaId)!!
        require(cuentas.autenticar(cuenta.usuario, cambio.actual) != null) { "La contrasena actual no es correcta" }
        cuentas.cambiarPassword(cuentaId, cambio.nueva)
    }

    // ----- Solo administradores -----

    @GetMapping("/usuarios")
    fun listar(@SessionAttribute(CUENTA) cuentaId: String): List<CuentaVista> {
        exigirAdmin(cuentaId)
        return cuentas.todas().map { vista(it) }
    }

    @PostMapping("/usuarios")
    fun crear(@SessionAttribute(CUENTA) cuentaId: String, @RequestBody nueva: CuentaNueva): CuentaVista {
        exigirAdmin(cuentaId)
        return vista(cuentas.crear(nueva.usuario, nueva.password, nueva.admin))
    }

    @DeleteMapping("/usuarios/{id}")
    fun borrar(@SessionAttribute(CUENTA) cuentaId: String, @PathVariable id: String) {
        exigirAdmin(cuentaId)
        // Asi siempre queda al menos un administrador
        require(id != cuentaId) { "No puedes borrar tu propia cuenta" }
        // Se busca antes de borrar: el id llega de la URL y se usa para nombrar un archivo
        val cuenta = cuentas.porId(id) ?: throw NoSuchElementException("No existe la cuenta")
        cuentas.borrar(cuenta.id)
        perfiles.borrarTodas(cuenta.id)
    }

    // ----- Ayudas -----

    private fun entrar(cuenta: Cuenta, request: HttpServletRequest): CuentaVista {
        // Sesion nueva: no se hereda nada (ni conexiones abiertas) de quien estaba antes
        request.getSession(false)?.invalidate()
        request.getSession(true).setAttribute(CUENTA, cuenta.id)
        return vista(cuenta)
    }

    private fun exigirAdmin(cuentaId: String) {
        check(cuentas.porId(cuentaId)?.admin == true) { "Solo un administrador puede gestionar usuarios" }
    }

    /** Lo que se manda al navegador: nunca el hash. */
    private fun vista(cuenta: Cuenta) = CuentaVista(cuenta.id, cuenta.usuario, cuenta.admin)
}
