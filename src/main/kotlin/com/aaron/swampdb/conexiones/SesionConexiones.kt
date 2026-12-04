package com.aaron.swampdb.conexiones

import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Component
import org.springframework.web.context.annotation.SessionScope
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.ConcurrentHashMap

/**
 * Las conexiones JDBC abiertas.
 *
 * La web no tiene memoria: cada peticion es independiente. Con @SessionScope Spring crea
 * UN objeto de esta clase por cada navegador (lo reconoce por una cookie) y lo conserva
 * entre peticiones. Asi cada usuario tiene sus propias conexiones y no ve las de otros.
 */
@Component
@SessionScope
class SesionConexiones {
    // Mapa: id del perfil -> conexion abierta.
    // ConcurrentHashMap es seguro si llegan varias peticiones al mismo tiempo.
    private val abiertas = ConcurrentHashMap<String, Connection>()

    /** Inicia sesion en SQL Server. Si el usuario o la contrasena fallan, lanza SQLException. */
    fun abrir(perfil: Perfil, password: String): Connection {
        cerrar(perfil.id) // si ya habia una abierta, se reemplaza
        val con = DriverManager.getConnection(perfil.jdbcUrl(), perfil.usuario, password)
        abiertas[perfil.id] = con
        return con
    }

    /** La conexion ya abierta de un perfil. */
    fun obtener(perfilId: String): Connection {
        val con = abiertas[perfilId]
        if (con == null || con.isClosed) {
            throw IllegalStateException("No hay sesion abierta para esta conexion. Inicia sesion de nuevo.")
        }
        return con
    }

    /** Ids de los perfiles con conexion abierta. */
    fun conectadas(): Set<String> = abiertas.filterValues { con -> !con.isClosed }.keys

    fun cerrar(perfilId: String) {
        // remove la saca del mapa y la devuelve; null si no estaba
        val con = abiertas.remove(perfilId) ?: return
        try {
            con.close()
        } catch (e: SQLException) {
            // Si falla al cerrar no hay nada que hacer: ya no esta en el mapa
        }
    }

    /** @PreDestroy: Spring lo llama cuando la sesion expira. Evita dejar conexiones abiertas. */
    @PreDestroy
    fun cerrarTodas() {
        // toList() hace una copia para poder borrar del mapa mientras se recorre
        for (perfilId in abiertas.keys.toList()) {
            cerrar(perfilId)
        }
    }
}
