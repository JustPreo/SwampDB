package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.TipoObjeto
import org.springframework.stereotype.Component
import java.sql.Connection

/**
 * DDL = Data Definition Language: las sentencias CREATE y ALTER.
 *
 * Esta clase solo reparte el trabajo: segun el tipo de objeto llama a la funcion
 * que sabe reconstruir su CREATE leyendo las vistas de catalogo sys.*.
 * Cada tema esta en su propio archivo de esta carpeta.
 */
@Component
class GeneradorDdl {

    /**
     * @param id identificador que se mando en el arbol de objetos. Casi siempre es un
     * numero (object_id). En los indices es "object_id.index_id".
     */
    fun generar(con: Connection, tipo: TipoObjeto, id: String): String {
        // En Kotlin, "when" es como un switch que ademas devuelve un valor
        return when (tipo) {
            TipoObjeto.TABLA -> ddlTabla(con, id.toInt())
            TipoObjeto.VISTA -> ddlVista(con, id.toInt())
            TipoObjeto.PROCEDIMIENTO -> ddlCodigo(con, id.toInt())
            TipoObjeto.FUNCION -> ddlCodigo(con, id.toInt())
            TipoObjeto.TRIGGER -> ddlTrigger(con, id.toInt())
            TipoObjeto.SECUENCIA -> ddlSecuencia(con, id.toInt())
            TipoObjeto.INDICE -> {
                // Un indice no tiene un numero propio: se identifica por su tabla y su posicion
                val partes = id.split(".")
                val objectId = partes[0].toInt()
                val indexId = partes[1].toInt()
                ddlIndice(con, objectId, indexId)
            }
            TipoObjeto.TABLESPACE -> ddlFilegroup(con, id.toInt())
            TipoObjeto.USUARIO -> ddlUsuario(con, id.toInt())
        }
    }
}
