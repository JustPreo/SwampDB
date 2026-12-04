// Diagrama de tablas (entidad-relación) dibujado en SVG, sin librerías.
// Los colores van como atributos y no en el CSS para que el .svg exportado se vea igual.

const ALTO_TITULO = 28, ALTO_FILA = 19, LETRA = 7.3; // medidas en píxeles
let datos = null;      // lo que respondió el backend
let posiciones = {};   // id de tabla -> { x, y, ancho, alto }
let zoom = 1;

function svg(tag, atributos = {}, ...hijos) {
  const e = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [k, v] of Object.entries(atributos)) e.setAttribute(k, v);
  e.append(...hijos);
  return e;
}

async function verDiagrama() {
  if (!perfilActivo) return;
  mostrarPanel("panelDiagrama");
  const lienzo = $("lienzo");
  lienzo.replaceChildren(cargando("Dibujando el mapa del pantano…"));
  try {
    datos = await api(`/perfiles/${perfilActivo}/diagrama`);
    if (!datos.tablas.length) {
      lienzo.replaceChildren(el("p", { className: "mensaje", textContent: "Esta base de datos no tiene tablas. Cambia la base en Editar conexión." }));
      return;
    }
    acomodar();
    dibujar();
  } catch (e) {
    lienzo.replaceChildren(el("p", { className: "error", textContent: e.message }));
  }
}
$("tabDiagrama").addEventListener("click", verDiagrama);

/**
 * Posición inicial: las tablas que no dependen de nadie van a la izquierda,
 * las que apuntan a ellas en la columna siguiente, y así.
 */
function acomodar() {
  const nivel = {};
  const calcular = (id, visitadas) => {
    if (nivel[id] !== undefined) return nivel[id];
    if (visitadas.has(id)) return 0; // hay un ciclo de llaves
    visitadas.add(id);
    const padres = datos.relaciones.filter((r) => r.desde === id && r.hacia !== id).map((r) => r.hacia);
    return (nivel[id] = padres.length ? 1 + Math.max(...padres.map((p) => calcular(p, visitadas))) : 0);
  };
  datos.tablas.forEach((t) => calcular(t.id, new Set()));

  posiciones = {};
  const relacionadas = new Set(datos.relaciones.flatMap((r) => [r.desde, r.hacia]));
  const grupos = [];
  for (const t of datos.tablas) {
    const g = relacionadas.has(t.id) ? nivel[t.id] : grupos.length + 99; // las sueltas van al final
    const clave = g > 98 ? 99 : g;
    (grupos[clave] ??= []).push(t);
  }
  let x = 30;
  for (const grupo of grupos.filter(Boolean)) {
    let y = 30, ancho = 0;
    for (const t of grupo) {
      const largo = Math.max(t.nombre.length + 2, ...t.columnas.map((c) => c.nombre.length + c.tipo.length + 7));
      const p = { ancho: Math.round(largo * LETRA) + 20, alto: ALTO_TITULO + t.columnas.length * ALTO_FILA + 6 };
      // si la columna ya es muy alta, se abre otra al lado
      if (y > 30 && y + p.alto > 1100) { x += ancho + 90; y = 30; ancho = 0; }
      posiciones[t.id] = Object.assign(p, { x, y });
      y += p.alto + 30;
      ancho = Math.max(ancho, p.ancho);
    }
    x += ancho + 90;
  }
}

function dibujar() {
  const raiz = svg("svg", { xmlns: "http://www.w3.org/2000/svg", "font-family": "JetBrains Mono, Consolas, monospace", "font-size": 12 });
  const lineas = svg("g", { fill: "none", stroke: "#d6ee63", "stroke-width": 1.6 });
  raiz.append(lineas, ...datos.tablas.map((t) => caja(t, raiz, lineas)));
  $("lienzo").replaceChildren(raiz);
  unir(lineas);
  medir(raiz);
}

function caja(t, raiz, lineas) {
  const p = posiciones[t.id];
  const g = svg("g", { transform: `translate(${p.x},${p.y})`, cursor: "move" },
    svg("rect", { width: p.ancho, height: p.alto, rx: 8, fill: "#f1e2b6", stroke: "#2f1c0b", "stroke-width": 2 }),
    svg("rect", { width: p.ancho, height: ALTO_TITULO, rx: 8, fill: "#35500f" }),
    svg("text", { x: 10, y: 19, fill: "#f6ecd0", "font-weight": "bold" }, t.nombre));

  t.columnas.forEach((c, i) => {
    const y = ALTO_TITULO + i * ALTO_FILA + 15;
    g.append(
      svg("text", { x: 8, y, fill: "#8f2a14", "font-size": 10, "font-weight": "bold" }, c.pk ? "PK" : c.fk ? "FK" : ""),
      svg("text", { x: 28, y, fill: "#33200c", "font-weight": c.pk ? "bold" : "normal" }, c.nombre),
      svg("text", { x: p.ancho - 8, y, fill: "#6d5330", "text-anchor": "end" }, c.tipo));
  });

  g.menu = () => {
    const objeto = { id: t.id, esquema: t.nombre.slice(0, t.nombre.indexOf(".")), nombre: t.nombre.slice(t.nombre.indexOf(".") + 1) };
    return menuObjeto("TABLA", objeto, t.nombre);
  };

  // arrastrar la tabla
  g.addEventListener("pointerdown", (ev) => {
    if (ev.button !== 0) return;
    ev.preventDefault();
    raiz.append(g); // queda encima de las demás
    g.setPointerCapture(ev.pointerId);
    const inicio = { x: ev.clientX, y: ev.clientY, px: p.x, py: p.y };
    g.onpointermove = (m) => {
      p.x = Math.max(0, inicio.px + (m.clientX - inicio.x) / zoom);
      p.y = Math.max(0, inicio.py + (m.clientY - inicio.y) / zoom);
      g.setAttribute("transform", `translate(${p.x},${p.y})`);
      unir(lineas);
    };
    g.onpointerup = () => { g.onpointermove = g.onpointerup = null; medir(raiz); };
  });
  return g;
}

/** Dibuja una curva por cada llave foránea, desde la columna que apunta hasta la apuntada. */
function unir(lineas) {
  const altura = (id, columna) => {
    const i = datos.tablas.find((t) => t.id === id).columnas.findIndex((c) => c.nombre === columna);
    return posiciones[id].y + ALTO_TITULO + i * ALTO_FILA + 11;
  };
  lineas.replaceChildren(...datos.relaciones.filter((r) => posiciones[r.desde] && posiciones[r.hacia]).map((r) => {
    const a = posiciones[r.desde], b = posiciones[r.hacia];
    const y1 = altura(r.desde, r.columnas[0]), y2 = altura(r.hacia, r.referenciadas[0]);
    // de qué lado sale y llega la línea según dónde está cada tabla
    let x1, x2, s1, s2;
    if (b.x + b.ancho < a.x) { x1 = a.x; s1 = -1; x2 = b.x + b.ancho; s2 = 1; }
    else if (a.x + a.ancho < b.x) { x1 = a.x + a.ancho; s1 = 1; x2 = b.x; s2 = -1; }
    else { x1 = a.x + a.ancho; s1 = 1; x2 = b.x + b.ancho; s2 = 1; } // una sobre otra, o sobre sí misma
    const curva = 55;
    return svg("g", {},
      svg("path", { d: `M${x1},${y1} C${x1 + s1 * curva},${y1} ${x2 + s2 * curva},${y2} ${x2},${y2}` }),
      svg("circle", { cx: x1, cy: y1, r: 4, fill: "#d6ee63" }),                       // lado "muchos"
      svg("path", { d: `M${x2 + s2 * 9},${y2 - 7} v14`, "stroke-width": 2.5 }),       // lado "uno"
      svg("title", {}, `${r.nombre}: ${r.columnas.join(", ")} → ${r.referenciadas.join(", ")}`));
  }));
}

/** Tamaño del dibujo según las tablas y el zoom. */
function medir(raiz) {
  const ancho = Math.max(...Object.values(posiciones).map((p) => p.x + p.ancho)) + 80;
  const alto = Math.max(...Object.values(posiciones).map((p) => p.y + p.alto)) + 40;
  raiz.setAttribute("viewBox", `0 0 ${ancho} ${alto}`);
  raiz.setAttribute("width", ancho * zoom);
  raiz.setAttribute("height", alto * zoom);
}

function acercar(nuevo) {
  zoom = Math.min(2, Math.max(0.3, nuevo));
  const raiz = $("lienzo").querySelector("svg");
  if (raiz) medir(raiz);
}
$("btnAcercar").onclick = () => acercar(zoom * 1.2);
$("btnAlejar").onclick = () => acercar(zoom / 1.2);
$("btnReacomodar").onclick = verDiagrama;
$("lienzo").addEventListener("wheel", (ev) => {
  if (!ev.ctrlKey) return; // sin Ctrl, la rueda desplaza
  ev.preventDefault();
  acercar(zoom * (ev.deltaY < 0 ? 1.1 : 1 / 1.1));
}, { passive: false });

$("btnExportarSvg").onclick = () => {
  const raiz = $("lienzo").querySelector("svg");
  if (!raiz) return;
  const copia = raiz.cloneNode(true);
  copia.prepend(svg("rect", { width: "100%", height: "100%", fill: "#17240c" }));
  descargar(new XMLSerializer().serializeToString(copia), "diagrama.svg", "image/svg+xml");
};
