import { expect, test, type Page } from "@playwright/test";

import { ingresar } from "./ayudas";

/**
 * Movimiento y prefers-reduced-motion. La configuración corre todos los e2e con reducedMotion: "reduce"; acá se
 * comprueba que así no queda ninguna animación ni transición activa, y como control que sin "reduce" los mismos
 * elementos sí tienen sus duraciones (si no, la primera prueba pasaría aunque el CSS no hiciera nada).
 */

/** Animaciones y transiciones activas que duran más de 1 ms (con reduce, el CSS las deja en 0,01 ms). */
async function animacionesLargas(page: Page): Promise<string[]> {
  return page.evaluate(() =>
    document
      .getAnimations()
      .filter((a) => Number(a.effect?.getComputedTiming().duration ?? 0) > 1)
      .map((a) => {
        const nombre = "transitionProperty" in a ? (a as CSSTransition).transitionProperty : (a as CSSAnimation).animationName;
        const destino = (a.effect as KeyframeEffect | null)?.target;
        return `${nombre} en ${destino?.tagName.toLowerCase() ?? "?"}`;
      }),
  );
}

/** La duración de transición más larga de un elemento (o de su pseudo-elemento), en ms. */
async function duracionMs(page: Page, selector: string, pseudo?: string): Promise<number> {
  return page.locator(selector).first().evaluate((el, ps) => {
    const valores = getComputedStyle(el, ps ?? null).transitionDuration.split(",");
    return Math.max(...valores.map((v) => (v.trim().endsWith("ms") ? parseFloat(v) : parseFloat(v) * 1000)));
  }, pseudo);
}

/**
 * Recorre lo que anima (navegación con la barra, pestañas de Equipo, el diálogo del código y un plegable) y en cada
 * paso anota las animaciones largas activas y la duración de la transición del elemento que se mueve.
 */
async function recorrer(page: Page) {
  const largas: string[] = [];
  const duraciones: Record<string, number> = {};
  const anotar = async (paso: string, selector: string, pseudo?: string) => {
    for (const a of await animacionesLargas(page)) largas.push(`${paso}: ${a}`);
    duraciones[paso] = await duracionMs(page, selector, pseudo);
  };

  await ingresar(page, "terapista");
  const barra = page.getByRole("navigation", { name: "Navegación principal" });

  await barra.getByRole("link", { name: "Agenda" }).click();
  await page.waitForURL("**/agenda");
  await anotar("indicador de la barra", '[data-testid="indicador-nav"]');

  await barra.getByRole("link", { name: "Equipo" }).click();
  await page.waitForURL("**/equipo");
  await page.getByRole("tab", { name: "Directorio" }).click();
  await anotar("panel de Equipo", "#panel-equipo");
  await anotar("pestaña", '[role="tab"]');

  await barra.getByRole("link", { name: "Mi puesto" }).click();
  await page.waitForURL("**/mi-puesto");
  await anotar("barra de avance", '[data-testid="barra-avance"]');
  await page.getByLabel("Ver otra área").selectOption({ label: "Traumatología" });
  await expect(page.getByRole("dialog")).toBeVisible();
  await anotar("diálogo", "dialog");
  await anotar("fondo del diálogo", "dialog", "::backdrop");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toHaveCount(0);

  await page.goto("/pedidos");
  await page.locator("details.plegable summary").first().click();
  await anotar("plegable", "details.plegable", "::details-content");

  return { largas, duraciones };
}

test.describe("movimiento", () => {
  test("con prefers-reduced-motion: reduce no queda ninguna transición ni animación activa", async ({ page }) => {
    const { largas, duraciones } = await recorrer(page);
    expect(largas).toEqual([]);
    for (const [paso, ms] of Object.entries(duraciones)) {
      expect(ms, `${paso}: ${ms} ms`).toBeLessThanOrEqual(0.01);
    }
  });

  test.describe("sin reduce (control)", () => {
    test.use({ reducedMotion: "no-preference" });

    test("los mismos elementos sí animan, con las duraciones de los tokens (150 a 300 ms)", async ({ page }) => {
      const { duraciones } = await recorrer(page);
      expect(duraciones).toEqual({
        "indicador de la barra": 300,
        pestaña: 150,
        "panel de Equipo": 300,
        "barra de avance": 300,
        diálogo: 220,
        "fondo del diálogo": 220,
        plegable: 300,
      });
    });
  });
});
