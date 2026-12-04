package com.aaron.swampdb.catalogo

/**
 * Los tipos de objeto que pide el enunciado.
 *
 * Es un "enum": una lista fija de valores. Cada uno tiene un titulo para la pantalla.
 * El orden de esta lista es el orden en que se muestran en el arbol.
 *
 * El enunciado tambien menciona "paquetes". No estan aqui porque SQL Server no los tiene
 * (la justificacion esta en README.md).
 */
enum class TipoObjeto(val titulo: String) {
    TABLA("Tablas"),
    VISTA("Vistas"),
    PROCEDIMIENTO("Procedimientos almacenados"),
    FUNCION("Funciones"),
    SECUENCIA("Secuencias"),
    TRIGGER("Triggers"),
    INDICE("Indices"),
    TABLESPACE("Tablespaces (filegroups)"),
    USUARIO("Usuarios"),
}

/**
 * Un objeto de la lista del arbol.
 *
 * "data class" es una clase que solo guarda datos; Kotlin le genera equals, toString y copy.
 *
 * @param id      sirve para pedir despues su DDL
 * @param esquema null en los objetos que no pertenecen a un esquema (usuarios, filegroups)
 * @param detalle texto extra que se muestra al lado del nombre
 */
data class ObjetoBD(val id: String, val esquema: String?, val nombre: String, val detalle: String? = null)
