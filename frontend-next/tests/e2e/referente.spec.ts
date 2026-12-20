import { expect, test } from "@playwright/test";

import { borrarAvisos, capturar, ingresar, unico } from "./ayudas";

const SOLO_TU_SECTOR = "Como referente solo podés publicar para tu sector";

test.describe("referente.neuro", () => {
  const titulo = unico("Aviso Neurorehabilitación e2e");
  const tituloKine = unico("Aviso Traumatología e2e");

  test.afterAll(async ({ browser }) => {
    const page = await browser.newPage();
    await ingresar(page, "referente.neuro");
    await borrarAvisos(page, [titulo, tituloKine]);
    await page.close();
  });

  test("ve las tareas de otra área en solo lectura con el código de acceso de la demo", async ({ page }) => {
    await ingresar(page, "referente.neuro");
    const sectores = (await (await page.request.get("/api/proxy/sectores")).json()) as { id: number; nombre: string }[];
    const trauma = sectores.find((s) => s.nombre === "Traumatología");
    expect(trauma).toBeDefined();
    const tareasTrauma = `/api/proxy/puesto/tareas?sectorId=${trauma?.id ?? 0}`;

    // Sin código, el backend no devuelve nada del área ajena, aunque se le pida directo.
    expect((await page.request.get(tareasTrauma)).status()).toBe(403);

    await page.goto("/gestion?seccion=tareas");
    await page.getByLabel("Sector", { exact: true }).selectOption({ label: "Traumatología" });
    const dialogo = page.getByRole("dialog", { name: "Ver Traumatología" });
    await expect(dialogo).toBeVisible();

    await dialogo.getByLabel("Código de acceso").fill("no-es-el-codigo");
    await dialogo.getByRole("button", { name: "Ver el área" }).click();
    await expect(dialogo.getByRole("alert")).toHaveText("El código de acceso no es válido. Pedíselo a tu referente.");
    await expect(page.getByText("Estás viendo Traumatología en solo lectura.")).toHaveCount(0);

    await dialogo.getByLabel("Código de acceso").fill("123CENTRO");
    await dialogo.getByRole("button", { name: "Ver el área" }).click();
    await expect(dialogo).toBeHidden();
    await expect(page.getByText("Estás viendo Traumatología en solo lectura.")).toBeVisible();
    await expect(page.getByText("Agregar tarea")).toHaveCount(0);
    await expect(page.getByRole("button", { name: "Quitar" })).toHaveCount(0);
    await capturar(page, "referente-area-ajena");

    // El desbloqueo vive en una cookie HttpOnly que el proxy manda al backend: ahora sí responde.
    expect((await page.request.get(tareasTrauma)).status()).toBe(200);
  });

  test("publica para su área y no puede publicar para Traumatología", async ({ page }) => {
    await ingresar(page, "referente.neuro");
    await page.goto("/publicar");
    const form = page.getByRole("form", { name: "Publicar aviso" });
    const destinos = form.getByRole("group", { name: "¿Para quién?" });

    // Solo ve su sector, ya marcado.
    await expect(destinos.getByRole("checkbox")).toHaveCount(1);
    await expect(destinos.getByRole("checkbox", { name: "Neurorehabilitación · Adultos" })).toBeChecked();
    await capturar(page, "referente-publicar");

    // 1) Aviso para su área: se publica.
    await form.getByLabel("Título").fill(titulo);
    await form.getByLabel("Texto").fill("Prueba de punta a punta para el sector.");
    await form.getByRole("button", { name: "Publicar aviso" }).click();
    await expect(page.getByRole("status").getByText("Aviso publicado")).toBeVisible();
    await expect(page.getByRole("article").filter({ hasText: titulo }).first()).toContainText("Para Neurorehabilitación · Adultos");

    // 2) Intento para Traumatología con el formulario manipulado (el destino cambiado a mano en el navegador):
    //    la validación lo frena con el mensaje debajo del campo "¿Para quién?".
    const sectores = (await (await page.request.get("/api/proxy/sectores")).json()) as { id: number; nombre: string }[];
    const traumatologia = sectores.find((s) => s.nombre === "Traumatología");
    expect(traumatologia).toBeDefined();

    await page.getByRole("tab", { name: "Aviso" }).click();
    await form.getByLabel("Título").fill(tituloKine);
    await form.getByLabel("Texto").fill("No debería publicarse.");
    await destinos
      .getByRole("checkbox")
      .evaluate((el, id) => ((el as HTMLInputElement).value = String(id)), traumatologia?.id ?? 0);
    await form.getByRole("button", { name: "Publicar aviso" }).click();
    await expect(destinos).toHaveAttribute("aria-invalid", "true");
    await expect(page.locator("#grupo-sectorIds-error")).toHaveText(SOLO_TU_SECTOR);
    await capturar(page, "referente-publicar-kinesiologia");

    // 3) Y si alguien saltea el frontend, el backend lo rechaza igual (la seguridad real está ahí).
    const res = await page.request.post("/api/proxy/avisos", {
      data: {
        titulo: tituloKine,
        cuerpo: "x",
        tipo: "NOVEDAD",
        fijado: false,
        requiereLectura: false,
        vigenteHasta: null,
        sectorIds: [traumatologia?.id],
      },
    });
    expect(res.status()).toBe(400);
    expect(((await res.json()) as { campos: Record<string, string> }).campos.sectorIds).toBe(SOLO_TU_SECTOR);
  });
});
