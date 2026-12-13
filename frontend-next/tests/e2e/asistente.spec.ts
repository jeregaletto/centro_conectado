import { expect, test, type Page } from "@playwright/test";

import { capturar, ingresar } from "./ayudas";

/**
 * Asistente de la biblioteca en la pantalla.
 * Los e2e corren contra el backend de demo en H2, que no tiene pgvector: ahí el asistente está deshabilitado y
 * no se llama a Gemini. Para recorrer el flujo de la pregunta se simula SOLO la respuesta del asistente en la red
 * del navegador (armada con el id real del documento). El PDF sí es real: pasa por el proxy y por el endpoint con
 * permisos. El RAG en sí (pgvector, permisos en el SQL, citas validadas) lo prueba AsistenteEndpointIT.
 */

const PASE_DE_GUARDIA = "Protocolo de pase de guardia";
const RESPUESTA = "El pase de guardia se hace en cada cambio de turno: a las 6, a las 14 y a las 22 horas.";

async function idDelDocumento(page: Page, titulo: string): Promise<number> {
  const res = await page.request.get("/api/proxy/biblioteca");
  expect(res.ok()).toBeTruthy();
  const docs = (await res.json()) as { id: number; titulo: string; tienePdf: boolean }[];
  const doc = docs.find((d) => d.titulo === titulo);
  expect(doc, titulo).toBeDefined();
  expect(doc!.tienePdf).toBe(true);
  return doc!.id;
}

test.describe("asistente de la biblioteca", () => {
  test("enfermero pregunta por el pase de guardia, ve la cita y abre el PDF", async ({ page }) => {
    await ingresar(page, "enfermero");
    const id = await idDelDocumento(page, PASE_DE_GUARDIA);

    await page.route("**/api/proxy/biblioteca/asistente/estado", (ruta) => ruta.fulfill({ json: { habilitado: true } }));
    let preguntaEnviada: unknown = null;
    await page.route("**/api/proxy/biblioteca/asistente", async (ruta) => {
      preguntaEnviada = ruta.request().postDataJSON();
      await ruta.fulfill({
        json: {
          encontrado: true,
          respuesta: RESPUESTA,
          fuentes: [
            {
              documentoId: id,
              titulo: PASE_DE_GUARDIA,
              version: "2.0",
              fragmento: 1,
              extracto: "1. Cuándo y dónde\nEl pase de guardia se hace en cada cambio de turno: a las 6, a las 14 y a las 22 horas.",
              tienePdf: true,
            },
          ],
        },
      });
    });

    await page.goto("/biblioteca");
    const campo = page.getByRole("textbox", { name: /qué querés saber/i });
    await campo.fill("¿A qué hora se hace el pase de guardia?");
    await expect(page.getByTestId("contador-pregunta")).toHaveText("39 / 500 caracteres");
    await page.getByRole("button", { name: "Preguntar" }).click();

    const respuesta = page.getByTestId("respuesta-asistente");
    await expect(respuesta.getByText(RESPUESTA, { exact: true })).toBeVisible();
    expect(preguntaEnviada).toEqual({ pregunta: "¿A qué hora se hace el pase de guardia?" });
    await expect(respuesta.getByText(PASE_DE_GUARDIA, { exact: true })).toBeVisible();
    await expect(respuesta.getByText("Versión 2.0 · Fragmento 1")).toBeVisible();

    // El extracto arranca plegado.
    const citado = respuesta.locator("details");
    await expect(citado).not.toHaveAttribute("open", "");
    await respuesta.getByText("Ver el texto citado").click();
    await expect(citado.getByText(/a las 6, a las 14 y a las 22 horas/)).toBeVisible();
    await capturar(page, "enfermero-asistente");

    // Abrir PDF: pestaña nueva, por el proxy, al endpoint con permisos (respuesta real del backend).
    const enlace = respuesta.getByRole("link", { name: `Abrir PDF: ${PASE_DE_GUARDIA}` });
    await expect(enlace).toHaveAttribute("href", `/api/proxy/biblioteca/documentos/${id}/pdf`);
    const respuestaPdf = page
      .context()
      .waitForEvent("response", (r) => r.url().endsWith(`/api/proxy/biblioteca/documentos/${id}/pdf`));
    await enlace.click();
    const pdf = await respuestaPdf;
    expect(pdf.status()).toBe(200);
    expect(pdf.headers()["content-type"]).toContain("application/pdf");
    expect(pdf.headers()["content-disposition"]).toContain("inline");
    expect(pdf.headers()["cache-control"]).toBe("private, no-store");
  });

  test("kinesio no puede abrir el PDF de Enfermería aunque conozca la ruta", async ({ page }) => {
    await ingresar(page, "enfermero");
    const id = await idDelDocumento(page, PASE_DE_GUARDIA);
    await page.context().clearCookies();

    await ingresar(page, "kinesio");
    const res = await page.request.get(`/api/proxy/biblioteca/documentos/${id}/pdf`);
    expect(res.status()).toBe(404);
    expect(res.headers()["content-type"]).not.toContain("application/pdf");
  });

  test("la pantalla muestra lo que dice /estado (en el backend de demo sin pgvector, no disponible)", async ({ page }) => {
    await ingresar(page, "enfermero");
    const estado = (await (await page.request.get("/api/proxy/biblioteca/asistente/estado")).json()) as {
      habilitado: boolean;
    };

    await page.goto("/biblioteca");
    const campo = page.getByRole("textbox", { name: /qué querés saber/i });
    if (estado.habilitado) {
      await expect(campo).toBeVisible();
    } else {
      await expect(page.getByText(/El asistente no está disponible en este momento/)).toBeVisible();
      await expect(campo).toHaveCount(0);
    }
  });
});
