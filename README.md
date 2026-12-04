# SwampDB

Administrador **web** de bases de datos **SQL Server**, con tema de pantano de ogro.

## Tecnología

Kotlin + Spring Boot en el servidor; HTML, CSS y JavaScript en el navegador.
El acceso a datos es JDBC directo con el driver `mssql-jdbc`: sin ORM ni librerías de
administración. La metadata sale solo de las vistas de catálogo `sys.*`; no se consulta
`information_schema`.

> Si se busca el texto `INFORMATION_SCHEMA` en el código, aparece como el **nombre de un
> usuario del sistema** que SQL Server crea en cada base (y en un comentario). No es una
> consulta a ese esquema.

## Instalar

Solo hace falta Docker con Docker Compose.

```bash
git clone https://github.com/JustPreo/SwampDB.git
cd SwampDB
docker compose up -d --build
```

Abre http://localhost:8080. La primera vez la página pide crear la cuenta de
administrador; después entra, pulsa **+** y agrega tu conexión a SQL Server.

| Dónde está tu SQL Server | Host que debes escribir |
|---|---|
| En la misma máquina que SwampDB | `host.docker.internal` |
| En otra máquina | Su IP o nombre |

SQL Server debe aceptar conexiones TCP (puerto 1433) y usuarios con contraseña.

SwampDB no trae base de datos: se conecta a un SQL Server que ya tengas, como pgAdmin con
PostgreSQL.

## Configuración

Opcional: copia `.env.example` como `.env`.

| Variable | Para qué | Por defecto |
|---|---|---|
| `APP_PORT` | Puerto de la página | `8080` |
| `SWAMPDB_ADMIN_USUARIO` y `SWAMPDB_ADMIN_PASSWORD` | Crear el administrador al arrancar | vacías |

**Si la publicas en internet**, define el administrador en `.env` antes de arrancar (si no,
lo crea la primera persona que abra la página) y ponla detrás de HTTPS.

## Usuarios

Hay dos inicios de sesión distintos:

1. **Cuenta de SwampDB:** quién puede usar la herramienta. El administrador crea las demás
   con el botón **Usuarios**. Cada cuenta ve solo sus conexiones guardadas.
2. **Usuario de SQL Server:** se pide al abrir cada conexión; su contraseña no se guarda.

¿Olvidaste la contraseña del administrador? Esto borra las cuentas (y deja sin dueño las
conexiones guardadas) para empezar de nuevo:

```bash
docker compose exec app rm /data/usuarios.json
```

## Uso

| Acción | Cómo |
|---|---|
| Entrar a SwampDB | La primera vez se crea el administrador; luego se pide usuario y contraseña. |
| Administrar usuarios | Botón **Usuarios** (solo administradores). Cada cuenta ve sus propias conexiones. |
| Guardar una conexión | Botón **+**. Se pueden guardar varias, a distintos servidores o bases. |
| Iniciar sesión | Clic en la conexión. El usuario se puede cambiar en ese momento. |
| Cambiar de usuario | Botón **⏏** en una conexión abierta. |
| Ver el DDL | Clic en un objeto del árbol. |
| Modificar | En vistas, procedimientos, funciones y triggers: **Convertir a ALTER**, editar y ejecutar. En los demás: escribir la sentencia `ALTER` en el editor. |
| Exportar el DDL | **Exportar .sql** descarga el contenido del editor. |
| Menú del clic derecho | Sobre una conexión, un objeto del árbol, una propiedad o un resultado. En los campos de texto queda el menú del navegador (copiar y pegar). |
| Editar una conexión | Clic derecho → **Editar conexión**. |
| Ver columnas | Flecha **▸** junto a una tabla o vista en el árbol. |
| Ver propiedades | Clic derecho en una tabla o vista → **Propiedades**: columnas, llaves, índices, checks y triggers. |
| Cambiar una tabla | En Propiedades: botones **+** para agregar; clic derecho para modificar o eliminar. Siempre se muestra el SQL antes de ejecutarlo. |
| Ver el diagrama | Pestaña **Diagrama**: tablas, columnas y llaves foráneas. Se arrastran, hay zoom y se exporta a `.svg`. |
| Crear tabla o vista | Pestañas **Crear tabla** y **Crear vista**. |
| Ejecutar SQL | **Ctrl+Enter**. Si hay texto seleccionado, se ejecuta solo ese texto. |

## Objetos y de dónde sale su metadata

| Objeto del enunciado | En SQL Server | Vistas de catálogo |
|---|---|---|
| Tablas | Tablas | `sys.tables`, `sys.columns`, `sys.types`, `sys.schemas`, `sys.identity_columns`, `sys.default_constraints`, `sys.computed_columns`, `sys.key_constraints`, `sys.foreign_keys`, `sys.foreign_key_columns`, `sys.check_constraints` |
| Vistas | Vistas | `sys.views`, `sys.sql_modules` |
| Paquetes | **No aplica** | — |
| Procedimientos | Procedimientos | `sys.procedures`, `sys.sql_modules` |
| Funciones | Escalares y de tabla | `sys.objects`, `sys.sql_modules` |
| Secuencias | Secuencias | `sys.sequences`, `sys.types` |
| Triggers | De tabla, de vista y de base de datos | `sys.triggers`, `sys.sql_modules` |
| Índices | De tablas y de vistas indexadas | `sys.indexes`, `sys.index_columns`, `sys.data_spaces` |
| Tablespaces | **Filegroups** | `sys.filegroups`, `sys.database_files` |
| Usuarios | Usuarios de la base de datos | `sys.database_principals`, `sys.server_principals`, `sys.database_role_members`, `sys.database_permissions`, `sys.certificates`, `sys.asymmetric_keys` |

### Por qué los paquetes no aplican

Los paquetes (`PACKAGE`) son de Oracle: agrupan procedimientos, funciones y variables bajo
un nombre. SQL Server no tiene ese objeto ni una sentencia `CREATE PACKAGE`. Lo más
parecido para agrupar es un **esquema**, pero un esquema no tiene estado ni separa
especificación de cuerpo. Los *packages* de SSIS son otra cosa (procesos de carga de datos)
y no son objetos de programación de la base. Por eso no aparecen como categoría en el árbol.

### Diferencias con otros SGBD

- **Tablespaces:** el equivalente es el *filegroup*, un grupo de archivos de **una** base de
  datos. No existe `CREATE TABLESPACE`; se usa `ALTER DATABASE ... ADD FILEGROUP` y
  `ADD FILE`. `PRIMARY` nace con la base, por eso su DDL sale comentado. El archivo de log
  no pertenece a ningún filegroup y no se muestra.
- **Usuarios y logins:** el *login* autentica en el servidor y el *usuario* da acceso a una
  base. La herramienta muestra los usuarios de la base actual.
- **Secuencias:** además existe `IDENTITY` por columna, que no es un objeto aparte.
- **Lotes:** `GO` no es SQL; es un separador de las herramientas cliente. SwampDB lo
  implementa y lo ignora dentro de textos, identificadores y comentarios de bloque.

## Limitaciones

### Conexión
- Solo autenticación de SQL Server (usuario y contraseña). No hay autenticación de
  Windows ni de Entra ID.
- La conexión va cifrada, pero **acepta cualquier certificado**
  (`trustServerCertificate=true`).
- Si la contraseña expiró o debe cambiarse, el inicio de sesión falla; hay que cambiarla
  con otra herramienta.

### Metadata y permisos
- SQL Server **oculta la metadata** según los permisos. Un usuario sin permisos puede
  iniciar sesión y ver el árbol casi vacío. No es un error.
- Sin `VIEW DEFINITION`, o si el objeto se creó `WITH ENCRYPTION`, no se puede leer su
  código.
- Los objetos CLR no tienen código T-SQL.
- Los triggers de **servidor** no se muestran: no pertenecen a una base de datos.

### Generación de DDL
- En vistas, procedimientos, funciones y triggers se muestra el texto guardado en
  `sys.sql_modules`. Si un objeto se renombró con `sp_rename`, ese texto conserva el
  nombre anterior.
- El DDL de una tabla incluye columnas, restricciones e índices. **No** incluye triggers
  (están en su categoría) ni permisos (salen en el DDL del usuario).
- **No** se generan: esquemas, tipos creados con `CREATE TYPE`, funciones y esquemas de
  partición, certificados ni logins. Deben existir antes de ejecutar el DDL en otra base.
- **No** se reproducen opciones avanzadas de tabla: temporales, en memoria, compresión,
  columnas `SPARSE`, `ROWGUIDCOL` o con máscara, `NOT FOR REPLICATION` ni propiedades
  extendidas.
- De índices se reconstruyen `CLUSTERED`, `NONCLUSTERED` y ambos `COLUMNSTORE`. Los XML,
  espaciales y hash solo se listan. No se reproducen todas las opciones de índice (sí
  `FILLFACTOR`, `IGNORE_DUP_KEY`, filtro, `INCLUDE` y deshabilitado).
- En secuencias, `START WITH` es el valor inicial con que se creó, no el valor actual.
- La contraseña de un usuario contenido no se puede leer: sale como `<contrasena>`.
- Los permisos de usuario cubren base de datos, esquemas, objetos y columnas; no otras
  clases (certificados, tipos, assemblies, etc.). Los roles no se listan como objetos.

### Creación visual
- **Tablas:** columnas, tipos más comunes, `NULL`, llave primaria, `IDENTITY(1,1)` y
  `DEFAULT`. Llaves foráneas, `UNIQUE` y `CHECK` se agregan en el editor.
- **Vistas:** se elige una tabla o vista y sus columnas. `JOIN` y `WHERE` se escriben en
  la consulta.

### Propiedades y cambios desde la interfaz
- Para modificar una llave o un CHECK se borra y se crea de nuevo dentro de una
  transacción. Se pierden opciones como `FILLFACTOR`, el filegroup o el estado
  deshabilitado.
- SQL Server no deja cambiar una llave primaria mientras una llave foránea la use.
- En llaves de varias columnas se usa el orden de las columnas de la tabla; se puede
  cambiar en el SQL antes de ejecutar.
- No se editan datos directamente en la rejilla.
- El diagrama muestra solo tablas (no vistas) y no guarda las posiciones al recargar.

### Ejecución de SQL
- Máximo 1000 filas por resultado; los valores binarios se recortan.
- No se admite `GO n` (repetir un lote).
- Si un lote falla, no se ejecutan los siguientes. Lo ya ejecutado **no** se revierte,
  salvo que el script use una transacción.
- No hay botón para cancelar una consulta larga.

### Seguridad de la aplicación
- SwampDB tiene cuentas propias (usuario y contraseña); la contraseña se guarda como hash
  PBKDF2 con sal. Son independientes de los usuarios de SQL Server.
- Solo hay dos niveles: administrador (gestiona cuentas) y usuario normal. Cualquier cuenta
  puede intentar conectarse a cualquier servidor que la aplicación alcance.
- No hay límite de intentos fallidos al iniciar sesión.
- Cambiar la contraseña no cierra las sesiones ya abiertas en otros navegadores.
- Si no se define el administrador por variables de entorno, lo crea la primera persona que
  abra la página.
- La aplicación no usa HTTPS por sí sola. Si se publica en internet, las contraseñas viajan
  sin cifrar entre el navegador y el servidor: conviene ponerla detrás de HTTPS.
