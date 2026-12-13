/**
 * Genera backend/biblioteca-pdf/<slug>.pdf a partir de los textos de demo del backend
 * (backend/src/main/resources/seed/biblioteca/<slug>.txt), para que "Abrir" muestre exactamente
 * el mismo texto que usa el asistente al citar.
 * Los PDF no van en public/: los sirve solo el backend (GET /api/biblioteca/documentos/{id}/pdf), con permisos.
 *
 * Uso (desde frontend-next):  node scripts/generar-pdfs-demo.mts
 * Usa el Chromium de Playwright (npx playwright install chromium, si no está).
 */
import { readdir, readFile } from "node:fs/promises";
import { join, resolve } from "node:path";

import { chromium } from "@playwright/test";

const ORIGEN = resolve(import.meta.dirname, "../../backend/src/main/resources/seed/biblioteca");
const DESTINO = resolve(import.meta.dirname, "../../backend/biblioteca-pdf");

function escapar(texto: string): string {
  return texto.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
}

/** Primera línea = título; "1. Algo" = subtítulo; el resto, párrafos. */
function html(texto: string): string {
  const [titulo = "", ...resto] = texto.replaceAll("\r\n", "\n").split("\n");
  const cuerpo = resto
    .map((l) => l.trim())
    .filter((l) => l.length > 0)
    .map((l) => (/^\d+\.\s/.test(l) ? `<h2>${escapar(l)}</h2>` : `<p>${escapar(l)}</p>`))
    .join("\n");
  return `<!DOCTYPE html>
<html lang="es-AR"><head><meta charset="utf-8"><title>${escapar(titulo)}</title>
<style>
  body { font-family: "Segoe UI", Arial, sans-serif; font-size: 12pt; line-height: 1.5; color: #1a1a1a; margin: 0; }
  h1 { font-size: 20pt; margin: 0 0 12pt; color: #0e5c4f; }
  h2 { font-size: 13pt; margin: 16pt 0 4pt; color: #0e5c4f; }
  p { margin: 0 0 6pt; }
  footer { margin-top: 24pt; font-size: 9pt; color: #555; border-top: 1px solid #ccc; padding-top: 6pt; }
</style></head>
<body><h1>${escapar(titulo)}</h1>
${cuerpo}
<footer>Documento ficticio de demostración · Centro Conectado</footer>
</body></html>`;
}

const archivos = (await readdir(ORIGEN)).filter((a) => a.endsWith(".txt")).sort();
const navegador = await chromium.launch();
try {
  const pagina = await navegador.newPage();
  for (const archivo of archivos) {
    const slug = archivo.slice(0, -".txt".length);
    await pagina.setContent(html(await readFile(join(ORIGEN, archivo), "utf8")));
    await pagina.pdf({
      path: join(DESTINO, `${slug}.pdf`),
      format: "A4",
      margin: { top: "20mm", bottom: "20mm", left: "20mm", right: "20mm" },
    });
    console.log(`backend/biblioteca-pdf/${slug}.pdf`);
  }
} finally {
  await navegador.close();
}
