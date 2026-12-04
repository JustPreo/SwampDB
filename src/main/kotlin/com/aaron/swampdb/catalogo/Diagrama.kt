package com.aaron.swampdb.catalogo

import com.aaron.swampdb.catalogo.ddl.tipoSql
import org.springframework.stereotype.Component
import java.sql.Connection

data class ColumnaDiagrama(val nombre: String, val tipo: String, val pk: Boolean, val fk: Boolean)

data class TablaDiagrama(val id: String, val nombre: String, val columnas: List<ColumnaDiagrama>)

/** Una llave foranea: la linea que va de la tabla "desde" a la tabla "hacia". */
data class Relacion(
    val nombre: String,
    val desde: String,
    val hacia: String,
    val columnas: List<String>,
    val referenciadas: List<String>,
)

data class DatosDiagrama(val tablas: List<TablaDiagrama>, val relaciones: List<Relacion>)

/**
 * Los datos del diagrama de tablas (entidad-relacion). Solo dos consultas a sys.*:
 * todas las columnas de todas las tablas, y todas las llaves foraneas.
 * El dibujo lo hace la pagina.
 */
@Component
class Diagrama {

    fun de(con: Connection) = DatosDiagrama(tablas(con), relaciones(con))

    private fun tablas(con: Connection): List<TablaDiagrama> {
        // EXISTS responde si/no: esta columna es parte de la llave primaria? y de una foranea?
        val filas = con.filas(
            """
            SELECT t.object_id, s.name AS esquema, t.name AS tabla, c.name,
                   ty.name AS tipo, ty.is_user_defined, ts.name AS tipo_esquema,
                   c.max_length, c.precision, c.scale,
                   CAST(CASE WHEN EXISTS (
                       SELECT 1 FROM sys.key_constraints kc
                       JOIN sys.index_columns ic ON ic.object_id = kc.parent_object_id AND ic.index_id = kc.unique_index_id
                       WHERE kc.type = 'PK' AND kc.parent_object_id = t.object_id AND ic.column_id = c.column_id
                   ) THEN 1 ELSE 0 END AS bit) AS pk,
                   CAST(CASE WHEN EXISTS (
                       SELECT 1 FROM sys.foreign_key_columns f
                       WHERE f.parent_object_id = t.object_id AND f.parent_column_id = c.column_id
                   ) THEN 1 ELSE 0 END AS bit) AS fk
            FROM sys.tables t
            JOIN sys.schemas s ON s.schema_id = t.schema_id
            JOIN sys.columns c ON c.object_id = t.object_id
            JOIN sys.types ty ON ty.user_type_id = c.user_type_id
            JOIN sys.schemas ts ON ts.schema_id = ty.schema_id
            WHERE t.is_ms_shipped = 0
            ORDER BY s.name, t.name, c.column_id
            """,
        )
        // Vienen una fila por columna: se agrupan por tabla
        return filas.groupBy { it.str("object_id") }.map { (id, columnas) ->
            TablaDiagrama(
                id,
                "${columnas[0].str("esquema")}.${columnas[0].str("tabla")}",
                columnas.map { ColumnaDiagrama(it.str("name"), tipoSql(it), it.bool("pk"), it.bool("fk")) },
            )
        }
    }

    private fun relaciones(con: Connection): List<Relacion> {
        val filas = con.filas(
            """
            SELECT fk.object_id, fk.name, fk.parent_object_id, fk.referenced_object_id,
                   pc.name AS col, rc.name AS ref_col
            FROM sys.foreign_keys fk
            JOIN sys.foreign_key_columns fkc ON fkc.constraint_object_id = fk.object_id
            JOIN sys.columns pc ON pc.object_id = fkc.parent_object_id AND pc.column_id = fkc.parent_column_id
            JOIN sys.columns rc ON rc.object_id = fkc.referenced_object_id AND rc.column_id = fkc.referenced_column_id
            ORDER BY fk.name, fkc.constraint_column_id
            """,
        )
        // Una llave de dos columnas llega en dos filas: se agrupan por llave
        return filas.groupBy { it.str("object_id") }.values.map { pares ->
            Relacion(
                pares[0].str("name"),
                pares[0].str("parent_object_id"),
                pares[0].str("referenced_object_id"),
                pares.map { it.str("col") },
                pares.map { it.str("ref_col") },
            )
        }
    }
}
