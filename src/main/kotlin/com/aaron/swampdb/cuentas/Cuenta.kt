package com.aaron.swampdb.cuentas

/**
 * Una cuenta de SwampDB: con ella se entra a la pagina.
 *
 * NO es un usuario de SQL Server. Son dos inicios de sesion distintos:
 *   1. la cuenta de SwampDB  -> quien puede usar la herramienta
 *   2. el usuario de la base -> que puede hacer dentro de SQL Server
 *
 * @param hash la contrasena convertida (ver Contrasenas.kt). La contrasena nunca se guarda.
 */
data class Cuenta(
    val id: String,
    val usuario: String,
    val admin: Boolean, // el administrador puede crear y borrar cuentas
    val hash: String,
)
