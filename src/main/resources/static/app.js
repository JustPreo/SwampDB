// ---------- Estado ----------
let perfiles = [];
let perfilActivo = null;   // id del perfil seleccionado y conectado
let pendienteLogin = null; // perfil al que se está iniciando sesión

const $ = (id) => document.getElementById(id);

// Una sola función habla con el backend
async function api(ruta, opciones = {}) {
  const r = await fetch("/api" + ruta, {
    headers: { "Content-Type": "application/json" },
    ...opciones,
    body: opciones.body ? JSON.stringify(opciones.body) : undefined,
  });
  const texto = await r.text();
  const datos = texto ? JSON.parse(texto) : null;
  // La sesión de SwampDB expiró: se recarga y vuelve a aparecer el inicio de sesión
  if (r.status === 401) { location.reload(); }
  if (!r.ok) throw new Error(datos?.error || `Error ${r.status}`);
  return datos;
}

function el(tag, props = {}, ...hijos) {
  const e = document.createElement(tag);
  Object.assign(e, props);
  for (const h of hijos) if (h != null) e.append(h);
  return e;
}

// ---------- Conexiones ----------
async function cargarPerfiles() {
  perfiles = await api("/perfiles");
  const ul = $("listaPerfiles");
  ul.replaceChildren();
  if (perfiles.length === 0) ul.append(el("li", { className: "host", textContent: "Agrega una conexión con +" }));
  for (const { perfil, conectado } of perfiles) {
    const borrar = el("button", { className: "borrar", textContent: "✕", title: "Borrar conexión" });
    borrar.onclick = async (ev) => {
      ev.stopPropagation();
      if (!confirm(`¿Borrar la conexión "${perfil.nombre}"?`)) return;
      await api(`/perfiles/${perfil.id}`, { method: "DELETE" });
      if (perfilActivo === perfil.id) desactivar();
      cargarPerfiles();
    };
    const li = el("li", {
      className: (conectado ? "conectado " : "") + (perfilActivo === perfil.id ? "activo" : ""),
      title: `${perfil.usuario}@${perfil.host}:${perfil.puerto}/${perfil.base}`,
    },
      el("span", { className: "punto" }),
      el("span", { className: "nombre" }, perfil.nombre, el("br"),
        el("span", { className: "host", textContent: `${perfil.usuario}@${perfil.host}/${perfil.base}` })),
      conectado ? botonCambiarUsuario(perfil) : null,
      borrar);
    li.onclick = () => (conectado ? activar(perfil.id) : pedirLogin(perfil));
    li.menu = () => menuConexion(perfil, conectado);
    ul.append(li);
  }
}

/** Cierra la sesión abierta y vuelve a pedir usuario y contraseña. */
function botonCambiarUsuario(perfil) {
  const b = el("button", { className: "borrar", textContent: "⏏", title: "Cerrar sesión / entrar con otro usuario" });
  b.onclick = async (ev) => {
    ev.stopPropagation();
    await api(`/perfiles/${perfil.id}/desconectar`, { method: "POST" });
    if (perfilActivo === perfil.id) desactivar();
    await cargarPerfiles();
    pedirLogin(perfil);
  };
  return b;
}

let editando = ""; // id de la conexión que se edita ("" = es nueva)

/** Abre el diálogo de conexión, vacío o con los datos de la que se va a editar. */
function abrirPerfil(perfil) {
  $("formPerfil").reset();
  editando = perfil?.id ?? "";
  for (const [campo, valor] of Object.entries(perfil ?? {})) {
    const input = $("formPerfil").elements[campo];
    if (input) input.value = valor;
  }
  $("tituloPerfil").textContent = perfil ? "Editar conexión" : "Nueva conexión";
  $("dlgPerfil").returnValue = "";
  $("dlgPerfil").showModal();
}
$("btnNuevaConexion").onclick = () => abrirPerfil();
$("dlgPerfil").addEventListener("close", async () => {
  if ($("dlgPerfil").returnValue !== "ok") return;
  const f = new FormData($("formPerfil"));
  const p = Object.fromEntries(f);
  p.puerto = Number(p.puerto) || 1433;
  p.id = editando;
  try {
    const guardado = await api("/perfiles", { method: "POST", body: p });
    if (perfilActivo === guardado.id) desactivar();
    await cargarPerfiles();
    pedirLogin(guardado);
  } catch (e) {
    alert(e.message);
  }
});

function pedirLogin(perfil) {
  pendienteLogin = perfil;
  $("formLogin").reset();
  $("formLogin").elements.usuario.value = perfil.usuario;
  $("loginError").textContent = "";
  $("loginInfo").textContent = `${perfil.host}:${perfil.puerto} / ${perfil.base}`;
  $("dlgLogin").showModal();
}

$("formLogin").addEventListener("submit", async (ev) => {
  if (ev.submitter?.value !== "ok") return;
  ev.preventDefault(); // no cerrar hasta saber si conectó
  try {
    const info = await api(`/perfiles/${pendienteLogin.id}/conectar`, {
      method: "POST", body: Object.fromEntries(new FormData($("formLogin"))),
    });
    $("dlgLogin").close();
    $("estado").textContent = `${info.usuario} @ ${info.servidor} · ${info.base} · SQL Server ${info.version}`;
    $("estado").classList.add("en-linea");
    await activar(pendienteLogin.id);
  } catch (e) {
    $("loginError").textContent = e.message;
  }
});

async function activar(id) {
  if (perfilActivo !== id) {
    elegirObjeto(null);
    $("lienzo").replaceChildren();
    if (!$("panelDiagrama").hidden) mostrarPanel("panelSql");
  }
  perfilActivo = id;
  mostrarBienvenida(false);
  await cargarPerfiles();
  await cargarObjetos();
}

function desactivar() {
  perfilActivo = null;
  $("seccionObjetos").hidden = true;
  elegirObjeto(null);
  $("estado").textContent = "Sin conexión";
  $("estado").classList.remove("en-linea");
  mostrarBienvenida(true);
}

/** Alterna entre la portada del pantano y el área de trabajo. */
function mostrarBienvenida(visible) {
  $("bienvenida").hidden = !visible;
  $("taller").hidden = visible;
}
$("btnBienvenida").onclick = () => $("btnNuevaConexion").click();

/** Indicador de carga: una cebolla con sus capas. */
const cargando = (texto) =>
  el("p", { className: "cargando" }, el("span", { className: "cebolla" }), texto);

// ---------- Árbol de objetos ----------
async function cargarObjetos() {
  if (!perfilActivo) return;
  $("seccionObjetos").hidden = false;
  const arbol = $("arbol");
  // se recuerda qué capas estaban abiertas para dejarlas igual después de refrescar
  const abiertas = [...arbol.querySelectorAll("details[open]")].map((d) => d.className);
  arbol.replaceChildren(cargando("Pelando capas…"));
  try {
    const grupos = await api(`/perfiles/${perfilActivo}/objetos`);
    arbol.replaceChildren(...grupos.map(dibujarGrupo));
    for (const d of arbol.querySelectorAll("details")) d.open = abiertas.includes(d.className);
    llenarOrigenes(grupos);
  } catch (e) {
    arbol.replaceChildren(el("p", { className: "error", textContent: e.message }));
  }
}
$("btnRefrescar").onclick = cargarObjetos;

function dibujarGrupo(g) {
  const det = el("details", { className: "capa " + g.tipo.toLowerCase() },
    el("summary", {}, g.titulo + " ", el("span", { className: "cuenta", textContent: `(${g.objetos.length})` })));
  const ul = el("ul");
  for (const o of g.objetos) {
    const nombre = (o.esquema ? o.esquema + "." : "") + o.nombre;
    const texto = el("span", { className: "fila" }, nombre, o.detalle ? el("small", { textContent: "  " + o.detalle }) : null);
    const li = el("li", { title: nombre }, texto);
    texto.onclick = () => verDdl(g.tipo, o, nombre);
    li.menu = () => menuObjeto(g.tipo, o, nombre);
    if (g.tipo === "TABLA" || g.tipo === "VISTA") ponerColumnas(li, o);
    ul.append(li);
  }
  det.querySelector("summary").menu = () => menuGrupo(g.tipo);
  det.append(ul);
  return det;
}

// Tipos cuyo CREATE se convierte en ALTER cambiando solo la palabra
const CON_ALTER = ["VISTA", "PROCEDIMIENTO", "FUNCION", "TRIGGER"];
let archivoExportar = "script.sql";

async function verDdl(tipo, objeto, nombre) {
  elegirObjeto(tipo, objeto);
  mostrarPanel("panelSql");
  $("btnAlter").hidden = !CON_ALTER.includes(tipo);
  archivoExportar = nombre + ".sql";
  $("objetoActual").textContent = CON_ALTER.includes(tipo)
    ? `DDL de ${nombre} — para modificarlo: Convertir a ALTER, edita y ejecuta`
    : `DDL de ${nombre} — para modificarlo escribe la sentencia ALTER y ejecútala, o exporta el DDL`;
  try {
    const { sql } = await api(`/perfiles/${perfilActivo}/ddl?tipo=${tipo}&objeto=${encodeURIComponent(objeto.id)}`);
    $("editor").value = sql;
  } catch (e) {
    $("editor").value = "-- Error: " + e.message;
  }
}

// ---------- Editor SQL ----------
async function ejecutar(sql) {
  if (!perfilActivo) { alert("Primero conéctate a una base de datos."); return null; }
  const caja = $("resultados");
  caja.replaceChildren(cargando("Ejecutando… ¿Ya llegamos?"));
  try {
    const r = await api(`/perfiles/${perfilActivo}/sql`, { method: "POST", body: { sql } });
    caja.replaceChildren();
    r.resultados.forEach((res, i) => caja.append(dibujarResultado(res, i)));
    r.mensajes.forEach((m) => caja.append(el("p", { className: "mensaje", textContent: m })));
    if (r.error) caja.append(el("p", { className: "error", textContent: r.error }));
    else if (r.resultados.length === 0) caja.append(el("p", { className: "mensaje", textContent: "Comandos completados." }));
    if (/\b(create|alter|drop)\b/i.test(sql)) cargarObjetos();
    return r;
  } catch (e) {
    caja.replaceChildren(el("p", { className: "error", textContent: e.message }));
    return null;
  }
}

function dibujarResultado(res, i) {
  const div = el("div", { className: "resultado" });
  if (res.filasAfectadas != null) {
    div.append(el("p", { className: "mensaje", textContent: `(${res.filasAfectadas} filas afectadas)` }));
    return div;
  }
  div.append(el("div", { className: "meta", textContent:
    `Resultado ${i + 1}: ${res.filas.length} filas${res.truncado ? " (se muestran las primeras 1000)" : ""}` }));
  const tabla = el("table", { className: "grid" });
  tabla.append(el("thead", {}, el("tr", {}, ...res.columnas.map((c) => el("th", { textContent: c })))));
  const tbody = el("tbody");
  for (const fila of res.filas) {
    tbody.append(el("tr", {}, ...fila.map((v) =>
      v === null ? el("td", { className: "nulo", textContent: "NULL" }) : el("td", { textContent: String(v), title: String(v) }))));
  }
  tabla.append(tbody);
  tabla.menu = (ev) => menuResultado(res, ev);
  div.append(tabla);
  return div;
}

$("btnEjecutar").onclick = () => {
  const ed = $("editor");
  const seleccion = ed.value.substring(ed.selectionStart, ed.selectionEnd);
  ejecutar(seleccion.trim() ? seleccion : ed.value);
};
$("editor").addEventListener("keydown", (e) => {
  if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) { e.preventDefault(); $("btnEjecutar").click(); }
  if (e.key === "Tab") { e.preventDefault(); document.execCommand("insertText", false, "    "); }
});

/** Cambia el primer CREATE del objeto por ALTER, sin tocar los comentarios. */
function aAlter(sql) {
  let hecho = false;
  return sql.replace(
    /(--[^\n]*|\/\*[\s\S]*?\*\/)|\bCREATE(?:\s+OR\s+ALTER)?(?=\s+(?:VIEW|PROC|PROCEDURE|FUNCTION|TRIGGER)\b)/gi,
    (todo, comentario) => {
      if (comentario || hecho) return todo;
      hecho = true;
      return "ALTER";
    });
}
$("btnAlter").onclick = () => ($("editor").value = aAlter($("editor").value));

$("btnExportar").onclick = () => {
  const blob = new Blob([$("editor").value], { type: "text/sql" });
  const a = el("a", { href: URL.createObjectURL(blob), download: archivoExportar });
  a.click();
  URL.revokeObjectURL(a.href);
};

// ---------- Pestañas ----------
function mostrarPanel(id) {
  for (const b of document.querySelectorAll("#pestanas button")) b.classList.toggle("activa", b.dataset.panel === id);
  for (const p of document.querySelectorAll(".panel")) p.hidden = p.id !== id;
}
for (const b of document.querySelectorAll("#pestanas button")) b.onclick = () => mostrarPanel(b.dataset.panel);

const ident = (s) => "[" + s.trim().replaceAll("]", "]]") + "]";


// ---------- Crear tabla (visual) ----------
const TIPOS = ["int", "bigint", "smallint", "bit", "decimal", "varchar", "nvarchar", "char", "nchar", "text",
  "date", "datetime2", "time", "float", "money", "uniqueidentifier", "varbinary"];
const CON_TAMANO = { varchar: "50", nvarchar: "50", char: "10", nchar: "10", decimal: "10,2", varbinary: "MAX", datetime2: "7", time: "7" };

function agregarColumna(nombre = "", tipo = "int", pk = false, identity = false) {
  const tr = el("tr");
  const select = el("select");
  TIPOS.forEach((t) => select.append(el("option", { value: t, textContent: t, selected: t === tipo })));
  const tam = el("input", { type: "text", className: "corto", value: CON_TAMANO[tipo] || "" });
  select.onchange = () => { tam.value = CON_TAMANO[select.value] || ""; previaTabla(); };
  const celdas = [
    el("input", { type: "text", value: nombre, placeholder: "columna" }),
    select,
    tam,
    el("input", { type: "checkbox", checked: !pk }),
    el("input", { type: "checkbox", checked: pk }),
    el("input", { type: "checkbox", checked: identity }),
    el("input", { type: "text", className: "corto", placeholder: "ej. 0" }),
  ];
  const quitar = el("button", { textContent: "✕", title: "Quitar" });
  quitar.onclick = () => { tr.remove(); previaTabla(); };
  celdas.forEach((c) => tr.append(el("td", { className: c.type === "checkbox" ? "centro" : "" }, c)));
  tr.append(el("td", {}, quitar));
  $("tColumnas").append(tr);
  previaTabla();
}

function sqlTabla() {
  const filas = [...$("tColumnas").rows];
  const pk = [];
  const defs = filas.map((tr) => {
    const [nombre, tipo, tam, nulo, esPk, ident_, def] = tr.querySelectorAll("input, select");
    if (!nombre.value.trim()) return null;
    let s = `    ${ident(nombre.value)} ${tipo.value}`;
    if (tam.value.trim()) s += `(${tam.value.trim()})`;
    if (ident_.checked) s += " IDENTITY(1,1)";
    s += nulo.checked && !esPk.checked ? " NULL" : " NOT NULL";
    if (def.value.trim()) s += ` DEFAULT ${def.value.trim()}`;
    if (esPk.checked) pk.push(ident(nombre.value));
    return s;
  }).filter(Boolean);
  if (pk.length) defs.push(`    CONSTRAINT ${ident("PK_" + ($("tNombre").value.trim() || "tabla"))} PRIMARY KEY (${pk.join(", ")})`);
  return `CREATE TABLE ${ident($("tEsquema").value || "dbo")}.${ident($("tNombre").value || "nueva_tabla")} (\n${defs.join(",\n")}\n);`;
}
const previaTabla = () => ($("tPrevia").textContent = sqlTabla());
$("panelTabla").addEventListener("input", previaTabla);
$("btnAgregarColumna").onclick = () => agregarColumna();
$("btnCrearTabla").onclick = async () => {
  if (!$("tNombre").value.trim()) { alert("Ponle nombre a la tabla."); return; }
  const r = await ejecutar(sqlTabla());
  mostrarPanel("panelSql");
  $("editor").value = sqlTabla();
  if (r && !r.error) $("objetoActual").textContent = "Tabla creada.";
};
$("btnTablaAlEditor").onclick = () => { $("editor").value = sqlTabla(); mostrarPanel("panelSql"); };
agregarColumna("id", "int", true, true);
agregarColumna("nombre", "nvarchar");

// ---------- Crear vista (visual) ----------
const sqlVista = () =>
  `CREATE VIEW ${ident($("vEsquema").value || "dbo")}.${ident($("vNombre").value || "nueva_vista")}\nAS\n${$("vSelect").value.trim()}`;
const previaVista = () => ($("vPrevia").textContent = sqlVista());
$("panelVista").addEventListener("input", previaVista);

/** Llena la lista de tablas y vistas que pueden ser origen de la nueva vista. */
function llenarOrigenes(grupos) {
  const objetos = grupos.filter((g) => g.tipo === "TABLA" || g.tipo === "VISTA").flatMap((g) => g.objetos);
  const anterior = $("vOrigen").value;
  $("vOrigen").replaceChildren(
    el("option", { value: "", textContent: "— elige —" }),
    ...objetos.map((o) => el("option", {
      value: o.id, textContent: `${o.esquema}.${o.nombre}`, selected: o.id === anterior,
    })));
  // los objetos de otra conexión no sirven: se limpian las columnas
  if ($("vOrigen").value !== anterior || !anterior) $("vColumnas").replaceChildren();
  $("vOrigen").dataset.objetos = JSON.stringify(objetos);
}

$("vOrigen").onchange = async () => {
  const caja = $("vColumnas");
  caja.replaceChildren();
  const id = $("vOrigen").value;
  if (!id) return;
  try {
    const columnas = await api(`/perfiles/${perfilActivo}/columnas?objeto=${id}`);
    for (const c of columnas) {
      const casilla = el("input", { type: "checkbox", checked: true, value: c });
      casilla.onchange = armarSelect;
      caja.append(el("label", {}, casilla, " " + c));
    }
    armarSelect();
  } catch (e) {
    caja.textContent = e.message;
  }
};

function armarSelect() {
  const o = JSON.parse($("vOrigen").dataset.objetos).find((x) => x.id === $("vOrigen").value);
  const marcadas = [...$("vColumnas").querySelectorAll("input:checked")].map((c) => "    " + ident(c.value));
  $("vSelect").value = marcadas.length
    ? `SELECT\n${marcadas.join(",\n")}\nFROM ${ident(o.esquema)}.${ident(o.nombre)}`
    : "";
  previaVista();
}
$("btnCrearVista").onclick = async () => {
  if (!$("vNombre").value.trim() || !$("vSelect").value.trim()) { alert("Falta el nombre o la consulta."); return; }
  const sql = sqlVista();
  const r = await ejecutar(sql);
  mostrarPanel("panelSql");
  $("editor").value = sql;
  if (r && !r.error) $("objetoActual").textContent = "Vista creada.";
};
$("btnVistaAlEditor").onclick = () => { $("editor").value = sqlVista(); mostrarPanel("panelSql"); };

// ---------- Cuenta de SwampDB ----------
let cuenta = null;          // quién entró
let primerArranque = false; // todavía no existe ninguna cuenta

function pedirCuenta() {
  $("cuentaTitulo").textContent = primerArranque ? "¡Pantano nuevo!" : "¡Alto ahí!";
  $("cuentaLema").textContent = primerArranque
    ? "Crea la cuenta de administrador (contraseña de 8 caracteres o más)."
    : "Identifícate para entrar a SwampDB.";
  $("cuentaBoton").textContent = primerArranque ? "Crear administrador" : "Entrar";
  $("repetirPassword").hidden = !primerArranque;
  $("formCuenta").elements.repetida.required = primerArranque;
  $("dlgCuenta").showModal();
}
// No se puede cerrar con Escape: sin cuenta no hay nada que hacer detrás
$("dlgCuenta").addEventListener("cancel", (ev) => ev.preventDefault());
$("dlgCuenta").addEventListener("close", () => { if (!cuenta) $("dlgCuenta").showModal(); });

$("formCuenta").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const { usuario, password, repetida } = Object.fromEntries(new FormData($("formCuenta")));
  if (primerArranque && password !== repetida) { $("cuentaError").textContent = "Las contraseñas no coinciden."; return; }
  try {
    const ruta = primerArranque ? "/auth/configurar" : "/auth/login";
    entrar(await api(ruta, { method: "POST", body: { usuario, password } }));
    $("dlgCuenta").close();
  } catch (e) {
    $("cuentaError").textContent = e.message;
  }
});

function entrar(datos) {
  cuenta = datos;
  $("formCuenta").reset();
  $("cuentaError").textContent = "";
  $("menuCuenta").hidden = false;
  $("cuentaNombre").textContent = cuenta.usuario;
  $("btnUsuarios").hidden = !cuenta.admin;
  cargarPerfiles().catch((e) => ($("listaPerfiles").textContent = e.message));
}

// Recargar la página borra todo lo que había en pantalla
$("btnSalir").onclick = async () => {
  await api("/auth/salir", { method: "POST" });
  location.reload();
};

for (const b of document.querySelectorAll("dialog button.cerrar")) b.onclick = () => b.closest("dialog").close();

$("btnPassword").onclick = () => {
  $("formPassword").reset();
  $("passwordError").textContent = "";
  $("dlgPassword").showModal();
};
$("formPassword").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  try {
    await api("/auth/password", { method: "POST", body: Object.fromEntries(new FormData($("formPassword"))) });
    $("dlgPassword").close();
    alert("Contraseña cambiada.");
  } catch (e) {
    $("passwordError").textContent = e.message;
  }
});

async function cargarUsuarios() {
  const usuarios = await api("/usuarios");
  $("listaUsuarios").replaceChildren(...usuarios.map((u) => {
    const li = el("li", {}, el("span", { textContent: u.usuario + (u.admin ? " (administrador)" : "") }));
    if (u.id !== cuenta.id) {
      const borrar = el("button", { type: "button", textContent: "✕", title: "Borrar usuario" });
      borrar.onclick = async () => {
        if (!confirm(`¿Borrar el usuario "${u.usuario}" y sus conexiones guardadas?`)) return;
        try {
          await api(`/usuarios/${u.id}`, { method: "DELETE" });
          await cargarUsuarios();
        } catch (e) {
          $("usuarioError").textContent = e.message;
        }
      };
      li.append(borrar);
    }
    return li;
  }));
}
$("btnUsuarios").onclick = async () => {
  $("formUsuario").reset();
  $("usuarioError").textContent = "";
  await cargarUsuarios();
  $("dlgUsuarios").showModal();
};
$("formUsuario").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const datos = Object.fromEntries(new FormData($("formUsuario")));
  datos.admin = $("formUsuario").elements.admin.checked;
  try {
    await api("/usuarios", { method: "POST", body: datos });
    $("formUsuario").reset();
    $("usuarioError").textContent = "";
    await cargarUsuarios();
  } catch (e) {
    $("usuarioError").textContent = e.message;
  }
});

// ---------- Inicio ----------
api("/auth/estado").then((estado) => {
  primerArranque = !estado.configurado;
  if (estado.cuenta) entrar(estado.cuenta);
  else pedirCuenta();
}).catch((e) => ($("listaPerfiles").textContent = e.message));
