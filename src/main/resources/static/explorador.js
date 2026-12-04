// Menús del clic derecho, pestaña Propiedades y cambios a las tablas.
// Usa las funciones de app.js ($, el, api, ident, ejecutar...).

// ---------- Menú del clic derecho ----------
// Cada elemento con menú tiene una propiedad "menu": una función que devuelve las opciones.
// Una opción es [texto, acción, esPeligrosa] y null es una línea separadora.

document.addEventListener("contextmenu", (ev) => {
  // En los campos de texto se deja el menú del navegador, que sabe copiar y pegar
  if (ev.target.closest("input, textarea, select")) return;
  ev.preventDefault();
  cerrarMenu();
  if (document.querySelector("dialog[open]") || !cuenta) return;
  let nodo = ev.target;
  while (nodo && !nodo.menu) nodo = nodo.parentElement;
  mostrarMenu(nodo ? nodo.menu(ev) : menuGeneral(), ev.clientX, ev.clientY);
});

function mostrarMenu(opciones, x, y) {
  const menu = $("menu");
  // se quitan los separadores que quedaron al principio, al final o repetidos
  const limpias = opciones.filter((o, i) => o || (i > 0 && opciones[i - 1] && i < opciones.length - 1));
  menu.replaceChildren(...limpias.map((o) => {
    if (!o) return el("li", { className: "separador" });
    const [texto, accion, peligro] = o;
    const li = el("li", { textContent: texto, className: peligro ? "peligro" : "" });
    li.onclick = () => { cerrarMenu(); accion(); };
    return li;
  }));
  menu.hidden = false;
  // que no se salga de la pantalla
  menu.style.left = Math.min(x, innerWidth - menu.offsetWidth - 6) + "px";
  menu.style.top = Math.max(6, Math.min(y, innerHeight - menu.offsetHeight - 6)) + "px";
}
const cerrarMenu = () => ($("menu").hidden = true);
document.addEventListener("click", (ev) => { if (!ev.target.closest("#menu")) cerrarMenu(); });
document.addEventListener("keydown", (ev) => { if (ev.key === "Escape") cerrarMenu(); });
addEventListener("resize", cerrarMenu);
addEventListener("blur", cerrarMenu);

/** Copia al portapapeles. navigator.clipboard no existe en páginas http, por eso el textarea. */
function copiar(texto) {
  const caja = el("textarea", { value: texto });
  document.body.append(caja);
  caja.select();
  document.execCommand("copy");
  caja.remove();
}

const menuGeneral = () => [
  ["Nueva conexión", () => abrirPerfil()],
  ...(perfilActivo ? [["Ver diagrama", verDiagrama], ["Refrescar objetos", cargarObjetos]] : []),
];

function menuConexion(perfil, conectado) {
  return [
    conectado ? ["Abrir", () => activar(perfil.id)] : ["Conectar", () => pedirLogin(perfil)],
    conectado ? ["Ver diagrama", async () => { await activar(perfil.id); verDiagrama(); }] : null,
    conectado ? ["Desconectar", async () => {
      await api(`/perfiles/${perfil.id}/desconectar`, { method: "POST" });
      if (perfilActivo === perfil.id) desactivar();
      cargarPerfiles();
    }] : null,
    ["Editar conexión", () => abrirPerfil(perfil)],
    ["Duplicar", () => abrirPerfil({ ...perfil, id: "", nombre: perfil.nombre + " (copia)" })],
    null,
    ["Borrar conexión", async () => {
      if (!confirm(`¿Borrar la conexión "${perfil.nombre}"?`)) return;
      await api(`/perfiles/${perfil.id}`, { method: "DELETE" });
      if (perfilActivo === perfil.id) desactivar();
      cargarPerfiles();
    }, true],
  ];
}

const menuGrupo = (tipo) => [
  tipo === "TABLA" ? ["Crear tabla…", () => mostrarPanel("panelTabla")] : null,
  tipo === "TABLA" ? ["Ver diagrama", verDiagrama] : null,
  tipo === "VISTA" ? ["Crear vista…", () => mostrarPanel("panelVista")] : null,
  ["Refrescar objetos", cargarObjetos],
];

/** Escribe un texto de SQL: duplica las comillas simples. */
const texto = (s) => "N'" + s.replaceAll("'", "''") + "'";
const completo = (o) => (o.esquema ? ident(o.esquema) + "." : "") + ident(o.nombre);

/** Pone SQL en el editor y, si se pide, lo ejecuta. */
function alEditor(sql, correr) {
  mostrarPanel("panelSql");
  $("btnAlter").hidden = true;
  $("objetoActual").textContent = "SQL generado";
  $("editor").value = sql;
  if (correr) ejecutar(sql);
}

// Palabra de DROP según el tipo de objeto
const PALABRA = { TABLA: "TABLE", VISTA: "VIEW", PROCEDIMIENTO: "PROCEDURE", FUNCION: "FUNCTION", SECUENCIA: "SEQUENCE", TRIGGER: "TRIGGER" };

function menuObjeto(tipo, o, nombre) {
  const opciones = [["Ver DDL", () => verDdl(tipo, o, nombre)]];
  if (tipo === "TABLA" || tipo === "VISTA") {
    opciones.unshift(
      ["Ver datos", () => alEditor(`SELECT TOP 200 * FROM ${completo(o)};`, true)],
      ["Propiedades", () => verPropiedades(tipo, o)]);
    opciones.push(["Generar SELECT", () => generar("SELECT", o)]);
  }
  if (tipo === "TABLA") {
    opciones.push(
      ["Generar INSERT", () => generar("INSERT", o)],
      ["Generar UPDATE", () => generar("UPDATE", o)]);
  }
  if (tipo === "PROCEDIMIENTO") opciones.push(["Generar EXEC", () => alEditor(`EXEC ${completo(o)};`)]);
  if (tipo === "SECUENCIA") opciones.push(["Siguiente valor", () => alEditor(`SELECT NEXT VALUE FOR ${completo(o)};`)]);
  opciones.push(["Copiar nombre", () => copiar(completo(o))]);

  if (tipo === "TABLA" || tipo === "VISTA") {
    opciones.push(null, ["Renombrar…", () => pedirSql({
      titulo: `Renombrar ${nombre}`,
      campos: [{ id: "nuevo", label: "Nombre nuevo", valor: o.nombre }],
      armar: (v) => `EXEC sp_rename ${texto(completo(o))}, ${texto(v.nuevo)};`,
    })]);
  }
  if (tipo === "TABLA") opciones.push(["Vaciar (TRUNCATE)…", () => confirmar(`Vaciar ${nombre}`, `TRUNCATE TABLE ${completo(o)};`), true]);
  // Un trigger de base de datos no tiene esquema y se borra con "ON DATABASE"
  if (PALABRA[tipo]) {
    const cola = tipo === "TRIGGER" && !o.esquema ? " ON DATABASE" : "";
    opciones.push(["Eliminar…", () => confirmar(`Eliminar ${nombre}`, `DROP ${PALABRA[tipo]} ${completo(o)}${cola};`), true]);
  }
  return opciones;
}

async function generar(clase, o) {
  try {
    const columnas = (await api(`/perfiles/${perfilActivo}/columnas?objeto=${o.id}`)).map(ident);
    const lista = columnas.join(",\n    ");
    if (clase === "SELECT") alEditor(`SELECT\n    ${lista}\nFROM ${completo(o)};`);
    if (clase === "INSERT") alEditor(`INSERT INTO ${completo(o)} (\n    ${lista}\n)\nVALUES (\n    ${columnas.map(() => "NULL").join(",\n    ")}\n);`);
    if (clase === "UPDATE") alEditor(`UPDATE ${completo(o)}\nSET ${columnas.map((c) => c + " = NULL").join(",\n    ")}\nWHERE 1 = 0; -- cambia la condición`);
  } catch (e) {
    alert(e.message);
  }
}

function menuResultado(res, ev) {
  const td = ev.target.closest("td");
  const aTexto = (v) => (v === null ? "NULL" : String(v));
  const csv = (v) => (v === null ? "" : `"${String(v).replaceAll('"', '""')}"`);
  const enCsv = () => [res.columnas, ...res.filas].map((f) => f.map(csv).join(",")).join("\r\n");
  const fila = td ? res.filas[td.parentElement.sectionRowIndex] : null;
  return [
    ...(td ? [
      ["Copiar celda", () => copiar(aTexto(fila[td.cellIndex]))],
      ["Copiar fila", () => copiar(fila.map(aTexto).join("\t"))],
      null,
    ] : []),
    ["Copiar todo", () => copiar([res.columnas, ...res.filas].map((f) => f.map(aTexto).join("\t")).join("\n"))],
    ["Exportar CSV", () => descargar(enCsv(), "resultado.csv", "text/csv")],
  ];
}

function descargar(contenido, nombre, tipo) {
  const a = el("a", { href: URL.createObjectURL(new Blob([contenido], { type: tipo })), download: nombre });
  a.click();
  URL.revokeObjectURL(a.href);
}

// ---------- Columnas desplegables en el árbol ----------
const desplegadas = new Set(); // "conexión:objeto" que están abiertas, para conservarlas al refrescar

/** Agrega la flecha que muestra las columnas de una tabla o vista debajo de su nombre. */
function ponerColumnas(li, o) {
  const clave = `${perfilActivo}:${o.id}`;
  const flecha = el("button", { type: "button", className: "flecha", textContent: "▸", title: "Ver columnas" });
  const lista = el("ul", { className: "columnas-arbol", hidden: true });
  li.prepend(flecha);
  li.append(lista);

  const abrir = async () => {
    desplegadas.add(clave);
    flecha.textContent = "▾";
    lista.hidden = false;
    lista.replaceChildren(el("li", { textContent: "Cargando…" }));
    try {
      const secciones = await api(`/perfiles/${perfilActivo}/propiedades?objeto=${o.id}`);
      const [columnas, llaves, foraneas] = secciones.map((s) => s.filas);
      const primarias = llaves.filter((k) => k.clase.startsWith("PRIMARY")).flatMap((k) => separar(k.columnas));
      const apuntan = foraneas.flatMap((k) => separar(k.columnas));
      lista.replaceChildren(...columnas.map((c) => {
        const marca = primarias.includes(c.nombre) ? "PK" : apuntan.includes(c.nombre) ? "FK" : "";
        const detalle = c.tipo + (c["admite NULL"] === "no" ? " · NOT NULL" : "");
        const fila = el("li", { title: `${c.nombre}  ${detalle}` },
          el("b", { textContent: marca }), el("span", { textContent: c.nombre }), el("small", { textContent: c.tipo }));
        fila.menu = () => [["Copiar nombre", () => copiar(c.nombre)], ["Propiedades", () => verPropiedades(li.closest("details").classList.contains("vista") ? "VISTA" : "TABLA", o)]];
        return fila;
      }));
    } catch (e) {
      lista.replaceChildren(el("li", { textContent: e.message }));
    }
  };

  flecha.onclick = () => {
    if (lista.hidden) return abrir();
    desplegadas.delete(clave);
    flecha.textContent = "▸";
    lista.hidden = true;
  };
  if (desplegadas.has(clave)) abrir();
}

// ---------- Diálogo de cambios ----------
let alTerminar = null;

/**
 * Pide datos, muestra el SQL que sale de ellos y lo ejecuta.
 * campos: { id, label, valor, opciones (lista), casillas (lista), marca (sí/no) }
 */
function pedirSql({ titulo, campos = [], armar, despues }) {
  const controles = {};
  const valores = () => Object.fromEntries(campos.map((c) => {
    const control = controles[c.id];
    if (c.casillas) return [c.id, [...control.querySelectorAll("input:checked")].map((i) => i.value)];
    return [c.id, c.marca !== undefined ? control.checked : control.value.trim()];
  }));
  const actualizar = () => ($("sqlPrevia").value = armar(valores()));
  const ponerCasillas = (caja, lista, marcadas = []) => caja.replaceChildren(
    ...lista.map((n) => el("label", {}, el("input", { type: "checkbox", value: n, checked: marcadas.includes(n) }), n)));

  $("sqlCampos").replaceChildren(...campos.map((c) => {
    if (c.casillas) {
      const caja = el("fieldset", {}, );
      ponerCasillas(caja, c.casillas, c.marcadas);
      controles[c.id] = caja;
      return el("label", {}, c.label, caja);
    }
    let control;
    if (c.opciones) {
      control = el("select", {}, ...c.opciones.map((o) => el("option", { value: o.valor ?? o, textContent: o.texto ?? o })));
      if (c.valor !== undefined) control.value = c.valor;
    } else if (c.marca !== undefined) {
      control = el("input", { type: "checkbox", checked: c.marca });
    } else {
      control = el("input", { type: "text", value: c.valor ?? "" });
    }
    controles[c.id] = control;
    return c.marca !== undefined
      ? el("label", { className: "en-linea" }, control, c.label)
      : el("label", {}, c.label, control);
  }));
  // Un campo puede llenar las casillas de otro (ej.: columnas de la tabla referenciada)
  for (const c of campos.filter((c) => c.alCambiar)) {
    controles[c.id].addEventListener("change", async () => {
      const [destino, lista] = await c.alCambiar(controles[c.id].value);
      ponerCasillas(controles[destino], lista);
      actualizar();
    });
  }
  // Al cambiar el tipo de dato se sugiere su tamaño habitual (sin él, varchar queda de 1 carácter)
  if (controles.tipo && controles.tam) {
    controles.tipo.addEventListener("change", () => (controles.tam.value = CON_TAMANO[controles.tipo.value] || ""));
  }
  $("sqlCampos").oninput = actualizar;
  $("sqlCampos").onchange = actualizar;
  $("sqlTitulo").textContent = titulo;
  $("sqlError").textContent = "";
  alTerminar = despues;
  actualizar();
  $("dlgSql").showModal();
}
const confirmar = (titulo, sql, despues) => pedirSql({ titulo, armar: () => sql, despues });

$("formSql").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  try {
    const r = await api(`/perfiles/${perfilActivo}/sql`, { method: "POST", body: { sql: $("sqlPrevia").value } });
    if (r.error) { $("sqlError").textContent = r.error; return; }
    $("dlgSql").close();
    await cargarObjetos();
    if (alTerminar) alTerminar();
    else { elegirObjeto(null); mostrarPanel("panelSql"); }
  } catch (e) {
    $("sqlError").textContent = e.message;
  }
});

// ---------- Propiedades ----------
let elegido = null; // { tipo, objeto } de la tabla o vista seleccionada
let tablas = [];    // para elegir la tabla referenciada por una llave foránea

/** Recuerda la tabla o vista seleccionada; con eso aparece la pestaña Propiedades. */
function elegirObjeto(tipo, objeto) {
  elegido = tipo === "TABLA" || tipo === "VISTA" ? { tipo, objeto } : null;
  $("tabPropiedades").hidden = !elegido;
  if (!elegido && !$("panelPropiedades").hidden) mostrarPanel("panelSql");
}
$("tabPropiedades").addEventListener("click", () => cargarPropiedades());

function verPropiedades(tipo, objeto) {
  elegirObjeto(tipo, objeto);
  mostrarPanel("panelPropiedades");
  cargarPropiedades();
}

async function cargarPropiedades() {
  const panel = $("panelPropiedades");
  const { tipo, objeto } = elegido;
  panel.replaceChildren(cargando("Pelando capas…"));
  try {
    const secciones = await api(`/perfiles/${perfilActivo}/propiedades?objeto=${objeto.id}`);
    const grupos = await api(`/perfiles/${perfilActivo}/objetos`);
    tablas = grupos.find((g) => g.tipo === "TABLA").objetos;
    panel.replaceChildren(
      el("h2", { textContent: `${objeto.esquema}.${objeto.nombre}` }),
      ...secciones.map((s) => dibujarSeccion(s, tipo, objeto, secciones[0].filas)));
  } catch (e) {
    panel.replaceChildren(el("p", { className: "error", textContent: e.message }));
  }
}

function dibujarSeccion(s, tipo, objeto, columnas) {
  const nombres = columnas.map((c) => c.nombre);
  const esTabla = tipo === "TABLA";
  const botones = (esTabla ? NUEVOS[s.id] ?? [] : []).map(([textoBoton, accion]) => {
    const b = el("button", { type: "button", textContent: textoBoton });
    b.onclick = () => accion(objeto, nombres);
    return b;
  });
  const caja = el("div", { className: "seccion" },
    el("div", { className: "barra" }, el("h3", { textContent: `${s.titulo} (${s.filas.length})` }), el("span", { className: "espacio" }), ...botones));
  if (!s.filas.length) {
    caja.append(el("p", { className: "vacia", textContent: "No tiene." }));
    return caja;
  }
  const encabezados = Object.keys(s.filas[0]);
  const cuerpo = el("tbody", {}, ...s.filas.map((fila) => {
    const tr = el("tr", {}, ...encabezados.map((h) => el("td", { textContent: fila[h] ?? "—", title: fila[h] ?? "" })));
    tr.menu = () => [
      ["Copiar nombre", () => copiar(fila.nombre)],
      ...(esTabla ? [null, ...opcionesFila(s.id, objeto, fila, nombres)] : []),
    ];
    return tr;
  }));
  caja.append(el("div", { className: "desliza" }, el("table", { className: "grid" },
    el("thead", {}, el("tr", {}, ...encabezados.map((h) => el("th", { textContent: h })))), cuerpo)));
  return caja;
}

const recargar = () => cargarPropiedades();
const tipoCompleto = (tipo, tam) => (tam ? `${tipo}(${tam})` : tipo);
const corto = (nombre) => nombre.replace(/\W+/g, "_");
const marcadas = (lista) => lista.map(ident).join(", ");

// Botones de cada sección
const NUEVOS = {
  columnas: [["+ Columna", (o) => pedirSql({
    titulo: "Nueva columna",
    campos: [
      { id: "nombre", label: "Nombre", valor: "columna" },
      { id: "tipo", label: "Tipo", opciones: TIPOS },
      { id: "tam", label: "Tamaño (si el tipo lo usa, ej. 50 o 10,2)" },
      { id: "nulo", label: "Admite NULL", marca: true },
      { id: "def", label: "Valor DEFAULT (opcional)" },
    ],
    armar: (v) => `ALTER TABLE ${completo(o)} ADD ${ident(v.nombre)} ${tipoCompleto(v.tipo, v.tam)} ${v.nulo ? "NULL" : "NOT NULL"}${v.def ? " DEFAULT " + v.def : ""};`,
    despues: recargar,
  })]],
  llaves: [
    ["+ Llave primaria", (o, columnas) => dialogoLlave(o, columnas, "PRIMARY KEY")],
    ["+ Única", (o, columnas) => dialogoLlave(o, columnas, "UNIQUE")],
  ],
  foraneas: [["+ Llave foránea", (o, columnas) => dialogoForanea(o, columnas)]],
  indices: [["+ Índice", (o, columnas) => pedirSql({
    titulo: "Nuevo índice",
    campos: [
      { id: "nombre", label: "Nombre", valor: corto(`IX_${o.nombre}`) },
      { id: "columnas", label: "Columnas", casillas: columnas },
      { id: "unico", label: "Único", marca: false },
    ],
    armar: (v) => `CREATE ${v.unico ? "UNIQUE " : ""}INDEX ${ident(v.nombre)} ON ${completo(o)} (${marcadas(v.columnas)});`,
    despues: recargar,
  })]],
  checks: [["+ CHECK", (o) => dialogoCheck(o)]],
};

/*
 * Varias sentencias que se aplican todas o ninguna. Con XACT_ABORT, si una falla SQL Server
 * deshace la transacción completa. (TRY/CATCH no sirve: hay errores que cortan el lote antes
 * de llegar al CATCH y la transacción quedaría abierta.)
 */
const todoONada = (sentencias) =>
  `SET XACT_ABORT ON;\nBEGIN TRANSACTION;\n${sentencias}\nCOMMIT;\nSET XACT_ABORT OFF;`;

/* En SQL Server una llave o un CHECK no se pueden alterar: se borran y se crean de nuevo. */
function reemplazar(o, anterior, nueva) {
  if (!anterior) return nueva;
  return todoONada(`ALTER TABLE ${completo(o)} DROP CONSTRAINT ${ident(anterior.nombre)};\n${nueva}`);
}
const separar = (lista) => (lista ? lista.split(", ") : []);

/** actual = la fila de la llave que se modifica; sin ella se crea una nueva. */
function dialogoLlave(o, columnas, clase, actual) {
  const prefijo = clase === "UNIQUE" ? "UQ" : "PK";
  pedirSql({
    titulo: (actual ? "Modificar " : "Nueva ") + (clase === "UNIQUE" ? "llave única" : "llave primaria"),
    campos: [
      { id: "nombre", label: "Nombre", valor: actual?.nombre ?? corto(`${prefijo}_${o.nombre}`) },
      { id: "columnas", label: "Columnas (la llave primaria no admite NULL)", casillas: columnas, marcadas: separar(actual?.columnas) },
      { id: "indice", label: "Índice", opciones: ["CLUSTERED", "NONCLUSTERED"], valor: actual?.indice ?? (clase === "UNIQUE" ? "NONCLUSTERED" : "CLUSTERED") },
    ],
    armar: (v) => reemplazar(o, actual,
      `ALTER TABLE ${completo(o)} ADD CONSTRAINT ${ident(v.nombre)} ${clase} ${v.indice} (${marcadas(v.columnas)});`),
    despues: recargar,
  });
}

async function dialogoForanea(o, columnas, actual) {
  const ACCIONES = ["NO ACTION", "CASCADE", "SET NULL", "SET DEFAULT"];
  const columnasDe = async (id) => (id ? await api(`/perfiles/${perfilActivo}/columnas?objeto=${id}`) : []);
  const referida = tablas.find((t) => `${t.esquema}.${t.nombre}` === actual?.referencia);
  // el catálogo escribe NO_ACTION; en SQL es NO ACTION
  const accion = (valor) => valor?.replace("_", " ") ?? "NO ACTION";
  pedirSql({
    titulo: actual ? "Modificar llave foránea" : "Nueva llave foránea",
    campos: [
      { id: "nombre", label: "Nombre", valor: actual?.nombre ?? corto(`FK_${o.nombre}`) },
      { id: "columnas", label: "Columnas de esta tabla", casillas: columnas, marcadas: separar(actual?.columnas) },
      {
        id: "tabla", label: "Tabla referenciada", valor: referida?.id ?? "",
        opciones: [{ valor: "", texto: "— elige —" }, ...tablas.map((t) => ({ valor: t.id, texto: `${t.esquema}.${t.nombre}` }))],
        alCambiar: async (id) => ["referencias", await columnasDe(id)],
      },
      {
        id: "referencias", label: "Columnas referenciadas",
        casillas: await columnasDe(referida?.id), marcadas: separar(actual?.["columnas referenciadas"]),
      },
      { id: "borrar", label: "Al borrar", opciones: ACCIONES, valor: accion(actual?.["al borrar"]) },
      { id: "actualizar", label: "Al actualizar", opciones: ACCIONES, valor: accion(actual?.["al actualizar"]) },
    ],
    armar: (v) => {
      const t = tablas.find((x) => x.id === v.tabla);
      return reemplazar(o, actual,
        `ALTER TABLE ${completo(o)} ADD CONSTRAINT ${ident(v.nombre)}\n` +
        `    FOREIGN KEY (${marcadas(v.columnas)})\n` +
        `    REFERENCES ${t ? completo(t) : "tabla"} (${marcadas(v.referencias)})\n` +
        `    ON DELETE ${v.borrar} ON UPDATE ${v.actualizar};`);
    },
    despues: recargar,
  });
}

function dialogoCheck(o, actual) {
  pedirSql({
    titulo: actual ? "Modificar CHECK" : "Nueva restricción CHECK",
    campos: [
      { id: "nombre", label: "Nombre", valor: actual?.nombre ?? corto(`CK_${o.nombre}`) },
      { id: "condicion", label: "Condición (ej. precio > 0)", valor: actual?.condicion ?? "" },
    ],
    armar: (v) => reemplazar(o, actual,
      `ALTER TABLE ${completo(o)} ADD CONSTRAINT ${ident(v.nombre)} CHECK (${v.condicion});`),
    despues: recargar,
  });
}

/** Opciones del clic derecho sobre una fila de las propiedades. */
function opcionesFila(seccion, o, fila, columnas) {
  const borrar = (texto, sql) => [texto, () => confirmar(texto.replace("…", ""), sql, recargar), true];
  const quitarRestriccion = `ALTER TABLE ${completo(o)} DROP CONSTRAINT ${ident(fila.nombre)};`;

  if (seccion === "columnas") {
    const [, tipo, tam] = fila.tipo.match(/^([^(]+)(?:\((.*)\))?$/) ?? [null, fila.tipo, ""];
    // Antes de borrar una columna con DEFAULT hay que borrar esa restricción
    const quitarColumna = `ALTER TABLE ${completo(o)} DROP COLUMN ${ident(fila.nombre)};`;
    const sqlQuitar = fila["restriccion default"]
      ? todoONada(`ALTER TABLE ${completo(o)} DROP CONSTRAINT ${ident(fila["restriccion default"])};\n${quitarColumna}`)
      : quitarColumna;
    return [
      ["Cambiar tipo o NULL…", () => pedirSql({
        titulo: `Modificar ${fila.nombre}`,
        campos: [
          { id: "tipo", label: "Tipo", opciones: [...new Set([tipo, ...TIPOS])], valor: tipo },
          { id: "tam", label: "Tamaño", valor: tam ?? "" },
          { id: "nulo", label: "Admite NULL", marca: fila["admite NULL"] === "si" },
        ],
        // los tipos propios ya vienen entre corchetes
        armar: (v) => `ALTER TABLE ${completo(o)} ALTER COLUMN ${ident(fila.nombre)} ${tipoCompleto(v.tipo, v.tam)} ${v.nulo ? "NULL" : "NOT NULL"};`,
        despues: recargar,
      })],
      ["Renombrar…", () => pedirSql({
        titulo: `Renombrar ${fila.nombre}`,
        campos: [{ id: "nuevo", label: "Nombre nuevo", valor: fila.nombre }],
        armar: (v) => `EXEC sp_rename ${texto(`${completo(o)}.${ident(fila.nombre)}`)}, ${texto(v.nuevo)}, 'COLUMN';`,
        despues: recargar,
      })],
      borrar("Eliminar columna…", sqlQuitar),
    ];
  }
  if (seccion === "llaves") {
    const clase = fila.clase.startsWith("PRIMARY") ? "PRIMARY KEY" : "UNIQUE";
    return [["Modificar llave…", () => dialogoLlave(o, columnas, clase, fila)], borrar("Eliminar llave…", quitarRestriccion)];
  }
  if (seccion === "foraneas") {
    return [["Modificar llave foránea…", () => dialogoForanea(o, columnas, fila)], borrar("Eliminar llave foránea…", quitarRestriccion)];
  }
  if (seccion === "checks") return [["Modificar CHECK…", () => dialogoCheck(o, fila)], borrar("Eliminar CHECK…", quitarRestriccion)];
  if (seccion === "indices") {
    // El índice de una llave se borra borrando la llave
    return [borrar("Eliminar índice…", fila["de una llave"] === "si"
      ? quitarRestriccion : `DROP INDEX ${ident(fila.nombre)} ON ${completo(o)};`)];
  }
  const nombre = `${ident(o.esquema)}.${ident(fila.nombre)}`;
  const activo = fila.activo === "si";
  return [
    [activo ? "Deshabilitar" : "Habilitar", () => confirmar(`${activo ? "Deshabilitar" : "Habilitar"} trigger`,
      `${activo ? "DISABLE" : "ENABLE"} TRIGGER ${nombre} ON ${completo(o)};`, recargar)],
    borrar("Eliminar trigger…", `DROP TRIGGER ${nombre};`),
  ];
}
