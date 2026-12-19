import { expect, test, type Page } from "@playwright/test";

import { CAPTURAS, ingresar } from "./ayudas";

/**
 * Asistente de la biblioteca en la pantalla (chat).
 * Los e2e corren contra el backend de demo en H2, que no tiene pgvector: ahí el asistente está deshabilitado y
 * no se llama a Gemini. Para recorrer el flujo de la pregunta se simula SOLO la respuesta del asistente en la red
 * del navegador (armada con el id real del documento). El PDF sí es real: pasa por el proxy y por el endpoint con
 * permisos. El RAG en sí (pgvector, permisos en el SQL, citas validadas) lo prueba AsistenteEndpointIT.
 * La respuesta se revela de a palabras (≤ 1,5 s): los expect esperan el texto final, y las fuentes aparecen al
 * terminar.
 */

const PASE_DE_GUARDIA = "Protocolo de pase de guardia";
const COBERTURA = "Protocolo de cobertura de ausencias en turno noche";
const PREGUNTA_PASE = "¿A qué hora se hace el pase de guardia?";
const PREGUNTA_AUSENCIA = "¿A quién aviso si falta alguien en el turno noche?";
const RESPUESTA_PASE = "El pase de guardia se hace en cada cambio de turno: a las 6, a las 14 y a las 22 horas.";
const RESPUESTA_AUSENCIA =
  "Antes de las 22:30, la persona a cargo del turno avisa a la supervisora de guardia de Enfermería al interno 214.";

async function idDelDocumento(page: Page, titulo: string): Promise<number> {
  const res = await page.request.get("/api/proxy/biblioteca");
  expect(res.ok()).toBeTruthy();
  const docs = (await res.json()) as { id: number; titulo: string; tienePdf: boolean }[];
  const doc = docs.find((d) => d.titulo === titulo);
  expect(doc, titulo).toBeDefined();
  expect(doc!.tienePdf).toBe(true);
  return doc!.id;
}

/**
 * Simula /estado habilitado y las respuestas del asistente según la pregunta. Devuelve las preguntas que
 * llegaron a la red, para verificar qué mandó la pantalla.
 */
async function simularAsistente(page: Page): Promise<unknown[]> {
  const idPase = await idDelDocumento(page, PASE_DE_GUARDIA);
  const idCobertura = await idDelDocumento(page, COBERTURA);
  const enviadas: unknown[] = [];
  await page.route("**/api/proxy/biblioteca/asistente/estado", (ruta) => ruta.fulfill({ json: { habilitado: true } }));
  await page.route("**/api/proxy/biblioteca/asistente", async (ruta) => {
    const cuerpo = ruta.request().postDataJSON() as { pregunta: string };
    enviadas.push(cuerpo);
    const esAusencia = cuerpo.pregunta === PREGUNTA_AUSENCIA;
    await ruta.fulfill({
      json: {
        encontrado: true,
        respuesta: esAusencia ? RESPUESTA_AUSENCIA : RESPUESTA_PASE,
        fuentes: [
          esAusencia
            ? {
                documentoId: idCobertura,
                titulo: COBERTURA,
                version: "1.1",
                fragmento: 2,
                extracto: "2. Aviso a la supervisión\n" + RESPUESTA_AUSENCIA,
                tienePdf: true,
              }
            : {
                documentoId: idPase,
                titulo: PASE_DE_GUARDIA,
                version: "2.0",
                fragmento: 1,
                extracto: "1. Cuándo y dónde\n" + RESPUESTA_PASE,
                tienePdf: true,
              },
        ],
      },
    });
  });
  return enviadas;
}

function chat(page: Page) {
  return {
    log: page.getByRole("log", { name: "Conversación con el asistente" }),
    campo: page.getByRole("textbox", { name: /qué querés saber/i }),
    enviar: page.getByRole("button", { name: "Enviar" }),
  };
}

/** Escribe, envía y espera que la respuesta termine de revelarse (las fuentes aparecen al final). */
async function preguntarYEsperar(page: Page, pregunta: string, respuesta: string, fuente: string) {
  const { log, campo, enviar } = chat(page);
  await campo.fill(pregunta);
  await enviar.click();
  await expect(log.getByText(pregunta, { exact: true })).toBeVisible();
  await expect(log.getByText(respuesta, { exact: true })).toBeVisible();
  await expect(log.getByRole("list", { name: "Fuentes" }).filter({ hasText: fuente })).toBeVisible();
  await expect(enviar).toBeEnabled();
}

/** El final de la última respuesta (su aviso de IA) queda a la vista, arriba de la barra de la pregunta. */
async function finalVisible(page: Page) {
  const aviso = page.getByRole("log").getByText(/Respuesta generada con IA/).last();
  const formulario = page.getByRole("form", { name: "Pregunta al asistente" });
  await expect(async () => {
    const cajaAviso = (await aviso.boundingBox())!;
    const cajaFormulario = (await formulario.boundingBox())!;
    expect(cajaAviso.y + cajaAviso.height).toBeLessThanOrEqual(cajaFormulario.y);
  }).toPass({ timeout: 5_000 });
}

test.describe("asistente de la biblioteca", () => {
  test("terapista pregunta por el pase de guardia, ve la cita y abre el PDF", async ({ page }) => {
    await ingresar(page, "terapista");
    const id = await idDelDocumento(page, PASE_DE_GUARDIA);
    const enviadas = await simularAsistente(page);

    await page.goto("/biblioteca");
    const { log, campo, enviar } = chat(page);
    await expect(page.getByRole("heading", { name: "Asistente de la Biblioteca" })).toBeVisible();
    await expect(page.getByText("Cada pregunta se responde por separado.")).toBeVisible();
    await expect(page.getByText("No escribas nombres, DNI ni datos de pacientes.", { exact: false })).toBeVisible();
    await campo.fill(PREGUNTA_PASE);
    await expect(page.getByTestId("contador-pregunta")).toHaveText("39 / 500 caracteres");
    await enviar.click();

    // La pregunta queda como burbuja y el campo se limpia.
    await expect(log.getByText(PREGUNTA_PASE, { exact: true })).toBeVisible();
    await expect(campo).toHaveValue("");
    await expect(log.getByText(RESPUESTA_PASE, { exact: true })).toBeVisible();
    expect(enviadas).toEqual([{ pregunta: PREGUNTA_PASE }]);

    const fuentes = log.getByRole("list", { name: "Fuentes" });
    await expect(fuentes.getByText(PASE_DE_GUARDIA, { exact: true })).toBeVisible();
    await expect(fuentes.getByText("Versión 2.0 · Fragmento 1")).toBeVisible();
    await expect(log.getByText(/Respuesta generada con IA/)).toBeVisible();
    // El foco vuelve al campo para seguir preguntando.
    await expect(campo).toBeFocused();

    // El extracto arranca plegado.
    const citado = fuentes.locator("details");
    await expect(citado).not.toHaveAttribute("open", "");
    await fuentes.getByText("Ver el texto citado").click();
    await expect(citado.getByText(/a las 6, a las 14 y a las 22 horas/)).toBeVisible();
    await page.screenshot({ path: `${CAPTURAS}/enfermero-asistente.png` });

    // Abrir PDF: pestaña nueva, por el proxy, al endpoint con permisos (respuesta real del backend).
    const enlace = fuentes.getByRole("link", { name: `Abrir PDF: ${PASE_DE_GUARDIA}` });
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

  test.describe("en escritorio (1280×900)", () => {
    test.use({ viewport: { width: 1280, height: 900 } });

    test("dos preguntas seguidas quedan en el historial, en orden, cada una con su fuente", async ({ page }) => {
      await ingresar(page, "terapista");
      const enviadas = await simularAsistente(page);
      await page.goto("/biblioteca");
      const { log } = chat(page);

      await preguntarYEsperar(page, PREGUNTA_PASE, RESPUESTA_PASE, PASE_DE_GUARDIA);
      await preguntarYEsperar(page, PREGUNTA_AUSENCIA, RESPUESTA_AUSENCIA, COBERTURA);

      expect(enviadas).toEqual([{ pregunta: PREGUNTA_PASE }, { pregunta: PREGUNTA_AUSENCIA }]);
      await expect(log.getByText("Vos", { exact: true })).toHaveCount(2);
      await expect(log.getByRole("list", { name: "Fuentes" })).toHaveCount(2);
      const texto = (await log.textContent()) ?? "";
      const orden = [PREGUNTA_PASE, RESPUESTA_PASE, PREGUNTA_AUSENCIA, RESPUESTA_AUSENCIA].map((t) => texto.indexOf(t));
      expect(orden.every((i) => i >= 0)).toBe(true);
      expect([...orden].sort((a, b) => a - b)).toEqual(orden);
      await finalVisible(page);
      await page.screenshot({ path: `${CAPTURAS}/enfermero-asistente-chat.png` });

      // "Nueva conversación" vacía el historial.
      await page.getByRole("button", { name: "Nueva conversación" }).click();
      await expect(log.getByText("Vos", { exact: true })).toHaveCount(0);
      await expect(page.getByRole("group", { name: "Preguntas sugeridas" })).toBeVisible();
    });
  });

  test.describe("en un celular (390×844)", () => {
    test.use({ viewport: { width: 390, height: 844 } });

    test("la barra de la pregunta queda arriba de la navegación y no tapa la última respuesta", async ({ page }) => {
      await ingresar(page, "terapista");
      await simularAsistente(page);
      await page.goto("/biblioteca");
      const { campo, enviar } = chat(page);
      const navegacion = page.getByRole("navigation", { name: "Navegación principal" });

      await preguntarYEsperar(page, PREGUNTA_PASE, RESPUESTA_PASE, PASE_DE_GUARDIA);
      await preguntarYEsperar(page, PREGUNTA_AUSENCIA, RESPUESTA_AUSENCIA, COBERTURA);

      // Ni el campo ni el botón quedan tapados por la barra de navegación de abajo.
      const nav = (await navegacion.boundingBox())!;
      for (const elemento of [campo, enviar]) {
        const caja = (await elemento.boundingBox())!;
        expect(caja.y + caja.height).toBeLessThanOrEqual(nav.y);
        expect(caja.y).toBeGreaterThanOrEqual(0);
      }
      await finalVisible(page);
      await page.screenshot({ path: `${CAPTURAS}/enfermero-asistente-chat-mobile.png` });
    });
  });

  test("kinesio no puede abrir el PDF de Neurorehabilitación Adultos aunque conozca la ruta", async ({ page }) => {
    await ingresar(page, "terapista");
    const id = await idDelDocumento(page, PASE_DE_GUARDIA);
    await page.context().clearCookies();

    await ingresar(page, "kinesio");
    const res = await page.request.get(`/api/proxy/biblioteca/documentos/${id}/pdf`);
    expect(res.status()).toBe(404);
    expect(res.headers()["content-type"]).not.toContain("application/pdf");
  });

  test("la pantalla muestra lo que dice /estado (en el backend de demo sin pgvector, no disponible)", async ({ page }) => {
    await ingresar(page, "terapista");
    const estado = (await (await page.request.get("/api/proxy/biblioteca/asistente/estado")).json()) as {
      habilitado: boolean;
    };

    await page.goto("/biblioteca");
    const { campo, log } = chat(page);
    if (estado.habilitado) {
      await expect(campo).toBeVisible();
      await expect(log).toBeVisible();
    } else {
      await expect(page.getByText(/El asistente no está disponible en este momento/)).toBeVisible();
      await expect(campo).toHaveCount(0);
      await expect(log).toHaveCount(0);
    }
  });
});
