import { readFileSync } from "node:fs";
import { join } from "node:path";

import { describe, expect, it } from "vitest";

/**
 * Contraste WCAG 2.x de la paleta (app/globals.css). Si alguien cambia un tono y un par baja del mínimo, falla acá.
 * Texto: 4,5:1 (AA). Bordes de campos y componentes: 3:1 (AA, 1.4.11). Los valores van al README ("Estilo").
 */
const css = readFileSync(join(process.cwd(), "app", "globals.css"), "utf8");
const raiz = css.slice(css.indexOf(":root {"), css.indexOf("}", css.indexOf(":root {")));

function token(nombre: string): string {
  const m = raiz.match(new RegExp(`--${nombre}:\\s*(#[0-9a-fA-F]{6})\\b`));
  if (!m) throw new Error(`Falta el token --${nombre} (o no es un #rrggbb) en :root de app/globals.css`);
  return m[1].toLowerCase();
}

function luminancia(hex: string): number {
  const n = parseInt(hex.slice(1), 16);
  const canal = (c: number) => {
    const v = c / 255;
    return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * canal(n >> 16) + 0.7152 * canal((n >> 8) & 255) + 0.0722 * canal(n & 255);
}

function contraste(a: string, b: string): number {
  const [claro, oscuro] = [luminancia(a), luminancia(b)].sort((x, y) => y - x);
  return (claro + 0.05) / (oscuro + 0.05);
}

const TEXTO = 4.5;
const COMPONENTE = 3;

// [texto o borde, fondo, mínimo, dónde se usa]
const PARES: [string, string, number, string][] = [
  ["primario", "pared", TEXTO, "bordó sobre el fondo (enlaces, botón secundario sobre la página)"],
  ["primario", "papel", TEXTO, "bordó sobre tarjetas"],
  ["papel", "primario", TEXTO, "texto blanco sobre bordó (botón primario, contador)"],
  ["papel", "primario-hover", TEXTO, "texto blanco sobre el bordó del hover"],
  ["primario", "primario-fondo", TEXTO, "botón secundario con hover"],
  ["tinta", "pared", TEXTO, "texto sobre el fondo"],
  ["tinta", "papel", TEXTO, "texto sobre tarjetas"],
  ["tinta-suave", "pared", TEXTO, "texto secundario chico sobre el fondo"],
  ["tinta-suave", "papel", TEXTO, "texto secundario chico sobre tarjetas"],
  ["tinta-suave", "pared-2", TEXTO, "pestañas no seleccionadas"],
  ["tinta", "pared-2", TEXTO, "texto sobre las barras grises"],
  ["borde", "papel", COMPONENTE, "borde de los campos sobre tarjetas"],
  ["borde", "pared", COMPONENTE, "borde de los campos sobre el fondo"],
  ["error", "error-fondo", TEXTO, "chip de error"],
  ["tinta", "error-fondo", TEXTO, "mensaje de error"],
  ["papel", "error", TEXTO, "toast de error"],
  ["ok", "ok-fondo", TEXTO, "chip de éxito"],
  ["tinta", "ok-fondo", TEXTO, "mensaje de éxito y tarea hecha"],
  ["info", "info-fondo", TEXTO, "chip informativo"],
  ["alerta", "alerta-fondo", TEXTO, "chip de alerta"],
  ["violeta", "violeta-fondo", TEXTO, "chip violeta"],
  ["papel", "tinta", TEXTO, "toast de confirmación"],
  ["primario", "papel", COMPONENTE, "foco visible (contorno bordó)"],
];

const ROLES_CON_TEXTO_BLANCO = ["rol-direccion", "rol-comunicacion", "rol-referente", "rol-profesional", "rol-administrativo"];

describe("contraste de la paleta (WCAG AA)", () => {
  it("los tonos del PDF son los de los tokens", () => {
    expect(token("primario")).toBe("#a8152e");
    expect(token("tinta")).toBe("#26262a");
    expect(token("tinta-suave")).toBe("#575759");
    expect(token("pared")).toBe("#f4f4f5");
  });

  it.each(PARES)("%s sobre %s: al menos %s:1 (%s)", (texto, fondo, minimo) => {
    expect(contraste(token(texto), token(fondo))).toBeGreaterThanOrEqual(minimo);
  });

  it.each(ROLES_CON_TEXTO_BLANCO)("encabezado de %s: texto blanco con 4,5:1 o más", (rol) => {
    expect(contraste(token("papel"), token(rol))).toBeGreaterThanOrEqual(TEXTO);
  });

  it("encabezado de maestranza: su ocre va con texto oscuro (el blanco no llega)", () => {
    expect(contraste(token("tinta"), token("rol-maestranza"))).toBeGreaterThanOrEqual(TEXTO);
    expect(contraste(token("papel"), token("rol-maestranza"))).toBeLessThan(TEXTO);
    expect(css).toMatch(/\[data-rol="MAESTRANZA"\]\s*\{\s*--texto-rol:\s*var\(--tinta\)/);
  });

  it("la fórmula coincide con los valores de referencia de WCAG", () => {
    expect(contraste("#000000", "#ffffff")).toBeCloseTo(21, 5);
    expect(contraste("#ffffff", "#ffffff")).toBeCloseTo(1, 5);
    expect(contraste("#767676", "#ffffff")).toBeCloseTo(4.54, 2);
  });
});
