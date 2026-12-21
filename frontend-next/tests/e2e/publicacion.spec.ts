import { expect, test } from "@playwright/test";

import { borrarAvisos, capturar, ingresar, unico } from "./ayudas";

const NO_PERMITIDO =
  "No podés publicar «Cambio de horario». Lo habilita la facultad «Publica cambios de horario», que asigna Gestión.";

/** Quién publica qué: la facultad la tiene una persona (Administración), no el rol de referente. */
test.describe("cambios de horario por facultad", () => {
  const titulo = unico("Cambio de horario e2e");

  test.afterAll(async ({ browser }) => {
    const page = await browser.newPage();
    await ingresar(page, "administracion");
    await borrarAvisos(page, [titulo]);
    await page.close();
  });

  test("Administración publica un cambio de horario para todo el Centro", async ({ page, browser }) => {
    await ingresar(page, "administracion");
    // Publicar no está en la barra: se abre desde los accesos de Inicio, solo para quien tiene permiso.
    await page.getByRole("navigation", { name: "Accesos" }).getByRole("link", { name: /^Publicar/ }).click();
    await expect(page).toHaveURL(/\/publicar/);

    // Solo lo que su facultad habilita: avisos de cambio de horario (sin pestaña Evento).
    await expect(page.getByRole("tab")).toHaveText(["Aviso", "Publicados"]);
    const form = page.getByRole("form", { name: "Publicar aviso" });
    const tipos = form.getByRole("group", { name: "Tipo de aviso" });
    await expect(tipos.getByRole("radio")).toHaveCount(1);
    await expect(tipos.getByRole("radio", { name: "Cambio de horario" })).toBeChecked();
    await capturar(page, "administracion-publicar");

    await form.getByLabel("Título").fill(titulo);
    await form.getByLabel("Texto").fill("Desde el lunes, la recepción abre a las 7.");

    // Un cambio de horario dice desde cuándo rige: sin la fecha, no se publica.
    await form.getByRole("button", { name: "Publicar aviso" }).click();
    await expect(form.getByLabel("Rige desde")).toHaveAttribute("aria-invalid", "true");
    await expect(page.getByText("Indicá desde qué día rige el cambio de horario")).toBeVisible();
    const manana = await page.evaluate(() => {
      const d = new Date(Date.now() + 24 * 3600 * 1000);
      return new Intl.DateTimeFormat("en-CA", { timeZone: "America/Argentina/Buenos_Aires" }).format(d);
    });
    await form.getByLabel("Rige desde").fill(manana);
    await form.getByRole("button", { name: "Publicar aviso" }).click();
    await expect(page.getByRole("status").getByText("Aviso publicado")).toBeVisible();
    await expect(page.getByRole("article").filter({ hasText: titulo }).first()).toBeVisible();

    // Llega a todo el Centro: lo ve una persona de otra área, en Inicio y en su Agenda el día que rige.
    const ctx = await browser.newContext();
    const otra = await ctx.newPage();
    await ingresar(otra, "kinesio");
    await expect(otra.getByRole("article").filter({ hasText: titulo })).toBeVisible();
    await otra.goto("/agenda");
    await otra.getByText("Todo el Centro", { exact: true }).click();
    const entrada = otra.getByRole("article").filter({ hasText: titulo });
    await expect(entrada).toContainText("Cambio de horario");
    await expect(entrada).toContainText("Empieza a regir");
    await expect(entrada.getByRole("link", { name: "Ver el aviso" })).toBeVisible();
    await ctx.close();
  });

  test("un referente no puede publicar un cambio de horario", async ({ page }) => {
    await ingresar(page, "referente.neuro");
    await page.goto("/publicar");
    const tipos = page.getByRole("form", { name: "Publicar aviso" }).getByRole("group", { name: "Tipo de aviso" });

    // El selector no lo ofrece...
    await expect(tipos.getByRole("radio", { name: "Novedad" })).toBeVisible();
    await expect(tipos.getByRole("radio", { name: "Cambio de horario" })).toHaveCount(0);

    // ...y si alguien saltea el frontend, el backend lo rechaza con un 403 que dice qué falta.
    const sectores = (await (await page.request.get("/api/proxy/sectores")).json()) as { id: number; nombre: string }[];
    const neuro = sectores.find((s) => s.nombre === "Neurorehabilitación · Adultos");
    expect(neuro).toBeDefined();
    const res = await page.request.post("/api/proxy/avisos", {
      data: {
        titulo: "No debería publicarse",
        cuerpo: "x",
        tipo: "CAMBIO_HORARIO",
        fijado: false,
        requiereLectura: false,
        vigenteHasta: null,
        sectorIds: [neuro?.id],
      },
    });
    expect(res.status()).toBe(403);
    expect(((await res.json()) as { mensaje: string }).mensaje).toBe(NO_PERMITIDO);
  });
});
