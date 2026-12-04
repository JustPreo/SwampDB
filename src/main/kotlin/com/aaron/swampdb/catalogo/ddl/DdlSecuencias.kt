package com.aaron.swampdb.catalogo.ddl

import com.aaron.swampdb.catalogo.bool
import com.aaron.swampdb.catalogo.fila
import com.aaron.swampdb.catalogo.nombreCompleto
import com.aaron.swampdb.catalogo.str
import java.sql.Connection

/*
 * CREATE SEQUENCE.
 * Una secuencia es un objeto que genera numeros consecutivos. Todo sale de sys.sequences.
 */
fun ddlSecuencia(con: Connection, objectId: Int): String {
    val secuencia = con.fila(
        """
        SELECT sc.name AS esquema, sq.name, ty.name AS tipo, ty.is_user_defined, ts.name AS tipo_esquema,
               sq.precision, sq.scale, sq.start_value, sq.increment,
               sq.minimum_value, sq.maximum_value, sq.is_cycling, sq.is_cached, sq.cache_size
        FROM sys.sequences sq
        JOIN sys.schemas sc ON sc.schema_id = sq.schema_id
        JOIN sys.types ty ON ty.user_type_id = sq.user_type_id
        JOIN sys.schemas ts ON ts.schema_id = ty.schema_id
        WHERE sq.object_id = ?
        """,
        objectId,
    )

    // CYCLE: al llegar al limite vuelve a empezar
    val ciclo = if (secuencia.bool("is_cycling")) "CYCLE" else "NO CYCLE"

    // CACHE: SQL Server reserva varios numeros en memoria para ir mas rapido.
    // Si cache_size es NULL, usa el tamano que el decida.
    val cache = if (!secuencia.bool("is_cached")) {
        "NO CACHE"
    } else if (secuencia["cache_size"] != null) {
        "CACHE ${secuencia.str("cache_size")}"
    } else {
        "CACHE"
    }

    val lineas = listOf(
        "CREATE SEQUENCE ${nombreCompleto(secuencia.str("esquema"), secuencia.str("name"))}",
        "    AS ${tipoSql(secuencia)}",
        "    START WITH ${secuencia.str("start_value")}",
        "    INCREMENT BY ${secuencia.str("increment")}",
        "    MINVALUE ${secuencia.str("minimum_value")}",
        "    MAXVALUE ${secuencia.str("maximum_value")}",
        "    $ciclo",
        "    $cache;",
    )
    return lineas.joinToString("\n")
}
