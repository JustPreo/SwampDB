package com.aaron.swampdb.catalogo

import com.aaron.swampdb.catalogo.ddl.tipoSql
import org.springframework.stereotype.Component
import java.sql.Connection

/** Una parte de las propiedades de una tabla: por ejemplo sus llaves. Cada fila es columna -> valor. */
data class Seccion(val id: String, val titulo: String, val filas: List<Map<String, Any?>>)

/**
 * Las propiedades de una tabla o vista, para la pestana "Propiedades". Solo LEE las vistas sys.*;
 * los cambios (agregar una llave, borrar una columna...) los arma la pagina como SQL
 * y se ejecutan igual que lo escrito en el editor.
 *
 * STRING_AGG une varias filas en un texto: asi una llave de dos columnas queda en una sola fila.
 */
@Component
class Propiedades {

    fun de(con: Connection, objectId: Int): List<Seccion> = listOf(
        Seccion("columnas", "Columnas", columnas(con, objectId)),
        Seccion("llaves", "Llaves primarias y únicas", llaves(con, objectId)),
        Seccion("foraneas", "Llaves foráneas", foraneas(con, objectId)),
        Seccion("indices", "Índices", indices(con, objectId)),
        Seccion("checks", "Restricciones CHECK", checks(con, objectId)),
        Seccion("triggers", "Triggers", triggers(con, objectId)),
    )

    private fun columnas(con: Connection, objectId: Int): List<Map<String, Any?>> {
        val filas = con.filas(
            """
            SELECT c.name, ty.name AS tipo, ty.is_user_defined, ts.name AS tipo_esquema,
                   c.max_length, c.precision, c.scale, c.is_nullable, c.is_identity,
                   dc.name AS default_nombre, dc.definition AS default_def
            FROM sys.columns c
            JOIN sys.types ty ON ty.user_type_id = c.user_type_id
            JOIN sys.schemas ts ON ts.schema_id = ty.schema_id
            LEFT JOIN sys.default_constraints dc ON dc.object_id = c.default_object_id
            WHERE c.object_id = ?
            ORDER BY c.column_id
            """,
            objectId,
        )
        return filas.map { fila ->
            mapOf(
                "nombre" to fila.str("name"),
                "tipo" to tipoSql(fila),
                "admite NULL" to if (fila.bool("is_nullable")) "si" else "no",
                "identity" to if (fila.bool("is_identity")) "si" else "no",
                "default" to fila["default_def"],
                "restriccion default" to fila["default_nombre"],
            )
        }
    }

    private fun llaves(con: Connection, objectId: Int) = con.filas(
        """
        SELECT kc.name AS nombre, kc.type_desc AS clase, i.type_desc AS indice,
               STRING_AGG(c.name, ', ') WITHIN GROUP (ORDER BY ic.key_ordinal) AS columnas
        FROM sys.key_constraints kc
        JOIN sys.indexes i ON i.object_id = kc.parent_object_id AND i.index_id = kc.unique_index_id
        JOIN sys.index_columns ic ON ic.object_id = kc.parent_object_id AND ic.index_id = kc.unique_index_id
        JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE kc.parent_object_id = ? AND ic.key_ordinal > 0
        GROUP BY kc.name, kc.type_desc, i.type_desc
        ORDER BY kc.type_desc, kc.name
        """,
        objectId,
    )

    private fun foraneas(con: Connection, objectId: Int) = con.filas(
        """
        SELECT fk.name AS nombre,
               STRING_AGG(pc.name, ', ') WITHIN GROUP (ORDER BY fkc.constraint_column_id) AS columnas,
               rs.name + '.' + rt.name AS referencia,
               STRING_AGG(rc.name, ', ') WITHIN GROUP (ORDER BY fkc.constraint_column_id) AS [columnas referenciadas],
               fk.delete_referential_action_desc AS [al borrar],
               fk.update_referential_action_desc AS [al actualizar]
        FROM sys.foreign_keys fk
        JOIN sys.foreign_key_columns fkc ON fkc.constraint_object_id = fk.object_id
        JOIN sys.columns pc ON pc.object_id = fkc.parent_object_id AND pc.column_id = fkc.parent_column_id
        JOIN sys.columns rc ON rc.object_id = fkc.referenced_object_id AND rc.column_id = fkc.referenced_column_id
        JOIN sys.tables rt ON rt.object_id = fk.referenced_object_id
        JOIN sys.schemas rs ON rs.schema_id = rt.schema_id
        WHERE fk.parent_object_id = ?
        GROUP BY fk.name, rs.name, rt.name, fk.delete_referential_action_desc, fk.update_referential_action_desc
        ORDER BY fk.name
        """,
        objectId,
    )

    private fun indices(con: Connection, objectId: Int) = con.filas(
        """
        SELECT i.name AS nombre, i.type_desc AS tipo,
               CASE WHEN i.is_unique = 1 THEN 'si' ELSE 'no' END AS unico,
               STRING_AGG(c.name, ', ') WITHIN GROUP (ORDER BY ic.key_ordinal) AS columnas,
               CASE WHEN i.is_primary_key = 1 OR i.is_unique_constraint = 1 THEN 'si' ELSE 'no' END AS [de una llave]
        FROM sys.indexes i
        LEFT JOIN sys.index_columns ic
               ON ic.object_id = i.object_id AND ic.index_id = i.index_id AND ic.is_included_column = 0
        LEFT JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        WHERE i.object_id = ? AND i.type > 0 AND i.is_hypothetical = 0
        GROUP BY i.name, i.type_desc, i.is_unique, i.is_primary_key, i.is_unique_constraint
        ORDER BY i.name
        """,
        objectId,
    )

    private fun checks(con: Connection, objectId: Int) = con.filas(
        "SELECT name AS nombre, definition AS condicion FROM sys.check_constraints WHERE parent_object_id = ? ORDER BY name",
        objectId,
    )

    private fun triggers(con: Connection, objectId: Int) = con.filas(
        """
        SELECT name AS nombre, CASE WHEN is_disabled = 1 THEN 'no' ELSE 'si' END AS activo
        FROM sys.triggers WHERE parent_id = ? ORDER BY name
        """,
        objectId,
    )
}
