package com.aaron.swampdb.web

import com.aaron.swampdb.catalogo.CatalogoSqlServer
import com.aaron.swampdb.catalogo.DatosDiagrama
import com.aaron.swampdb.catalogo.Diagrama
import com.aaron.swampdb.catalogo.Propiedades
import com.aaron.swampdb.catalogo.Seccion
import com.aaron.swampdb.catalogo.TipoObjeto
import com.aaron.swampdb.catalogo.ddl.GeneradorDdl
import com.aaron.swampdb.catalogo.fila
import com.aaron.swampdb.catalogo.str
import com.aaron.swampdb.conexiones.Perfil
import com.aaron.swampdb.conexiones.PerfilRepositorio
import com.aaron.swampdb.conexiones.SesionConexiones
import com.aaron.swampdb.sql.EjecutorSql
import com.aaron.swampdb.sql.RespuestaScript
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.SessionAttribute

/**
 * La API REST: la puerta de entrada del backend. Cada funcion atiende una direccion (endpoint).
 * Aqui no hay logica: cada funcion llama a la clase que sabe hacer el trabajo.
 *
 * Anotaciones:
 *   @GetMapping / @PostMapping / @DeleteMapping  metodo HTTP y ruta
 *   @PathVariable   valor que viene en la ruta:      /perfiles/{id}
 *   @RequestParam   valor que viene despues del "?": /ddl?tipo=TABLA
 *   @RequestBody    el JSON que envia el navegador
 *   @SessionAttribute  dato guardado en la sesion: aqui, el id de la cuenta que entro
 *
 * Para llegar aqui hay que haber iniciado sesion en SwampDB (ver ControlAcceso.kt).
 *
 * Los parametros del constructor los entrega Spring solo (inyeccion de dependencias).
 */
@RestController
@RequestMapping("/api") // todas las rutas empiezan con /api
class Api(
    private val perfiles: PerfilRepositorio,
    private val sesion: SesionConexiones,
    private val catalogo: CatalogoSqlServer,
    private val ddl: GeneradorDdl,
    private val ejecutor: EjecutorSql,
    private val propiedades: Propiedades,
    private val diagrama: Diagrama,
) {
    // ----- Conexiones guardadas -----

    /** Lista las conexiones e indica cuales estan abiertas en este navegador. */
    @GetMapping("/perfiles")
    fun listarPerfiles(@SessionAttribute(CUENTA) cuentaId: String): List<PerfilVista> {
        val abiertas = sesion.conectadas()
        return perfiles.todos(cuentaId).map { perfil -> PerfilVista(perfil, perfil.id in abiertas) }
    }

    @PostMapping("/perfiles")
    fun guardarPerfil(@SessionAttribute(CUENTA) cuentaId: String, @RequestBody perfil: Perfil): Perfil {
        perfil.jdbcUrl() // lanza un error si el host o la base estan mal escritos
        // Si se esta editando una conexion abierta, se cierra para que use los datos nuevos
        sesion.cerrar(perfil.id)
        return perfiles.guardar(cuentaId, perfil)
    }

    @DeleteMapping("/perfiles/{id}")
    fun borrarPerfil(@SessionAttribute(CUENTA) cuentaId: String, @PathVariable id: String) {
        sesion.cerrar(id)
        perfiles.borrar(cuentaId, id)
    }

    // ----- Inicio y cierre de sesion -----

    @PostMapping("/perfiles/{id}/conectar")
    fun conectar(
        @SessionAttribute(CUENTA) cuentaId: String,
        @PathVariable id: String,
        @RequestBody login: Login,
    ): InfoConexion {
        var perfil = perfiles.buscar(cuentaId, id)
        // Si escribieron otro usuario, se usa ese (solo para esta sesion, no se guarda)
        if (!login.usuario.isNullOrBlank()) {
            perfil = perfil.copy(usuario = login.usuario.trim())
        }
        val con = sesion.abrir(perfil, login.password)

        // Se pregunta al servidor con quien y a donde quedamos conectados
        val info = con.fila(
            "SELECT @@SERVERNAME AS servidor, CAST(SERVERPROPERTY('ProductVersion') AS nvarchar(50)) AS version, " +
                "SUSER_SNAME() AS usuario, DB_NAME() AS base",
        )
        return InfoConexion(info.str("servidor"), info.str("version"), info.str("usuario"), info.str("base"))
    }

    @PostMapping("/perfiles/{id}/desconectar")
    fun desconectar(@PathVariable id: String) {
        sesion.cerrar(id)
    }

    // ----- Objetos y DDL -----

    /** El arbol completo: por cada tipo de objeto, la lista de objetos. */
    @GetMapping("/perfiles/{id}/objetos")
    fun objetos(@PathVariable id: String): List<Grupo> {
        val con = sesion.obtener(id)
        // entries = todos los valores del enum, en orden
        return TipoObjeto.entries.map { tipo ->
            Grupo(tipo, tipo.titulo, catalogo.listar(con, tipo))
        }
    }

    /** El CREATE de un objeto. */
    @GetMapping("/perfiles/{id}/ddl")
    fun ddl(@PathVariable id: String, @RequestParam tipo: TipoObjeto, @RequestParam objeto: String): Ddl {
        val con = sesion.obtener(id)
        return Ddl(ddl.generar(con, tipo, objeto))
    }

    /** Columnas de una tabla o vista (para la pantalla de crear vista). */
    @GetMapping("/perfiles/{id}/columnas")
    fun columnas(@PathVariable id: String, @RequestParam objeto: Int): List<String> =
        catalogo.columnas(sesion.obtener(id), objeto)

    /** Columnas, llaves, indices... de una tabla o vista (pestana Propiedades). */
    @GetMapping("/perfiles/{id}/propiedades")
    fun propiedades(@PathVariable id: String, @RequestParam objeto: Int): List<Seccion> =
        propiedades.de(sesion.obtener(id), objeto)

    /** Todas las tablas con sus columnas y llaves foraneas (pestana Diagrama). */
    @GetMapping("/perfiles/{id}/diagrama")
    fun diagrama(@PathVariable id: String): DatosDiagrama = diagrama.de(sesion.obtener(id))

    // ----- Editor SQL -----

    @PostMapping("/perfiles/{id}/sql")
    fun ejecutar(@PathVariable id: String, @RequestBody script: Script): RespuestaScript =
        ejecutor.ejecutar(sesion.obtener(id), script.sql)
}
