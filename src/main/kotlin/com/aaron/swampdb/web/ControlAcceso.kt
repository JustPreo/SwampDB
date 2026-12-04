package com.aaron.swampdb.web

import com.aaron.swampdb.cuentas.CuentaRepositorio
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/** Nombre con el que se guarda en la sesion el id de la cuenta que entro. */
const val CUENTA = "cuentaId"

/**
 * El portero de la API. Un "interceptor" se ejecuta ANTES de cada endpoint:
 * si devuelve false, la peticion no llega.
 *
 * Todo /api/ pide haber iniciado sesion, menos lo necesario para poder iniciarla.
 * Los archivos de la pagina (HTML, CSS, JS) son publicos: no contienen datos.
 */
@Configuration
class ControlAcceso(private val cuentas: CuentaRepositorio) : WebMvcConfigurer, HandlerInterceptor {

    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(this)
            .addPathPatterns("/api/**")
            .excludePathPatterns("/api/auth/estado", "/api/auth/configurar", "/api/auth/login")
    }

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val sesion = request.getSession(false) // false = no crear una sesion si no hay
        val id = sesion?.getAttribute(CUENTA) as String?
        // Se comprueba que la cuenta siga existiendo: pudo borrarla un administrador
        if (id != null && cuentas.porId(id) != null) return true

        sesion?.invalidate()
        response.status = HttpServletResponse.SC_UNAUTHORIZED // 401
        response.contentType = "application/json"
        response.writer.write("""{"error":"Inicia sesion en SwampDB"}""")
        return false
    }
}
