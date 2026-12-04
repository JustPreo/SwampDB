package com.aaron.swampdb.conexiones

/**
 * Los datos de una conexion guardada.
 * La contrasena NO se guarda: se pide cada vez que el usuario inicia sesion.
 */
data class Perfil(
    val id: String = "", // vacio = conexion nueva, todavia sin guardar
    val nombre: String,
    val host: String,
    val puerto: Int = 1433, // puerto por defecto de SQL Server
    val base: String = "master",
    val usuario: String,
) {
    /**
     * La URL de JDBC le dice al driver a donde conectarse.
     *   encrypt=true                 la conexion con SQL Server va cifrada
     *   trustServerCertificate=true  acepta cualquier certificado (por ejemplo el autofirmado)
     *   loginTimeout=10              si en 10 segundos no conecta, da error
     */
    fun jdbcUrl(): String {
        // En la URL, ';' separa propiedades. Si se permitiera dentro del host o la base,
        // alguien podria agregar propiedades a escondidas. "require" lanza un error si no se cumple.
        require(';' !in host && ';' !in base) { "El host y la base de datos no pueden contener ';'" }
        require(':' !in host) { "En Host va solo el nombre o la IP; el puerto se escribe en su campo" }
        return "jdbc:sqlserver://$host:$puerto;databaseName=$base;encrypt=true;trustServerCertificate=true;loginTimeout=10"
    }
}
