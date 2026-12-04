package com.aaron.swampdb.web

import com.aaron.swampdb.catalogo.ObjetoBD
import com.aaron.swampdb.catalogo.TipoObjeto
import com.aaron.swampdb.conexiones.Perfil

/*
 * Los datos que viajan entre el navegador y el servidor.
 * Jackson convierte cada data class a JSON (y al reves) usando los nombres de sus propiedades.
 */

// ----- Lo que ENVIA el navegador -----

/** usuario es opcional: permite entrar con un usuario distinto al guardado. */
data class Login(val password: String, val usuario: String? = null)

data class Script(val sql: String)

/** Usuario y contrasena de una cuenta de SwampDB. */
data class Credenciales(val usuario: String, val password: String)

data class CambioPassword(val actual: String, val nueva: String)

data class CuentaNueva(val usuario: String, val password: String, val admin: Boolean = false)

// ----- Lo que RESPONDE el servidor -----

data class PerfilVista(val perfil: Perfil, val conectado: Boolean)

data class InfoConexion(val servidor: String, val version: String, val usuario: String, val base: String)

/** Una categoria del arbol: por ejemplo "Tablas" con todas las tablas. */
data class Grupo(val tipo: TipoObjeto, val titulo: String, val objetos: List<ObjetoBD>)

data class Ddl(val sql: String)

data class RespuestaError(val error: String)

/** configurado = ya existe alguna cuenta. cuenta = null si no se ha iniciado sesion. */
data class EstadoAcceso(val configurado: Boolean, val cuenta: CuentaVista?)

data class CuentaVista(val id: String, val usuario: String, val admin: Boolean)
