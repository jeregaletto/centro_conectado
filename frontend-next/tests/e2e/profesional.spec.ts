import { expect, test } from "@playwright/test";

import { capturar, ingresar } from "./ayudas";

const BLOQUEADA = "Esta área requiere código de acceso";
const INVALIDO = "El código de acceso no es válido. Pedíselo a tu referente.";

test.describe("terapista (profesional)", () => {
  test("ve otra área desde Mi puesto: código, solo lectura, vuelta a su área", async ({ page }) => {
    await ingresar(page, "terapista");
    const sectores = (await (await page.request.get("/api/proxy/sectores")).json()) as { id: number; nombre: string }[];
    const trauma = sectores.find((s) => s.nombre === "Traumatología");
    expect(trauma).toBeDefined();
    const tareasTrauma = `/api/proxy/puesto/tareas?sectorId=${trauma?.id ?? 0}`;

    // Sin código, el backend no le da nada del área ajena, aunque lo pida directo.
    expect((await page.request.get(tareasTrauma)).status()).toBe(403);

    await page.goto("/mi-puesto");
    await expect(page.getByRole("heading", { name: "Tareas de hoy" })).toBeVisible();
    await page.getByLabel("Ver otra área").selectOption({ label: "Traumatología" });

    // Bloqueada: el aviso, el cuadro del código con el foco en el campo, y nada del área ni de lo propio.
    await expect(page.getByRole("heading", { name: BLOQUEADA })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Tareas de hoy" })).toHaveCount(0);
    const dialogo = page.getByRole("dialog", { name: "Ver Traumatología" });
    await expect(dialogo).toBeVisible();
    const campo = dialogo.getByLabel("Código de acceso");
    await expect(campo).toBeFocused();

    // Esc cierra el cuadro; "Ingresar código" lo vuelve a abrir.
    await page.keyboard.press("Escape");
    await expect(dialogo).toBeHidden();
    await expect(page.getByRole("heading", { name: BLOQUEADA })).toBeVisible();
    await page.getByRole("button", { name: "Ingresar código" }).click();
    await expect(campo).toBeFocused();

    // Código incorrecto con Enter: el error, anunciado, y el área sigue bloqueada.
    await campo.fill("no-es-el-codigo");
    await campo.press("Enter");
    await expect(dialogo.getByRole("alert")).toHaveText(INVALIDO);
    await expect(page.getByRole("heading", { name: "Tareas del área" })).toHaveCount(0);

    // Código de la demo: solo lectura, con el vencimiento y sin botones de edición.
    await campo.fill("123CENTRO");
    await campo.press("Enter");
    await expect(dialogo).toBeHidden();
    await expect(page.getByText(/Viendo Traumatología \(solo lectura\) · vence en 30 min/)).toBeVisible();
    await expect(page.getByRole("heading", { name: "Tareas del área" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Avance de hoy" })).toBeVisible();
    await expect(page.getByRole("button", { name: /Agregar|Quitar/ })).toHaveCount(0);
    await capturar(page, "terapista-area-ajena");
    expect((await page.request.get(tareasTrauma)).status()).toBe(200);

    // Volver a su área y entrar de nuevo a la ajena: el desbloqueo sigue vigente, no pide el código.
    await page.getByRole("button", { name: "Volver a mi área" }).click();
    await expect(page.getByRole("heading", { name: "Tareas de hoy" })).toBeVisible();
    await page.getByLabel("Ver otra área").selectOption({ label: "Traumatología" });
    await expect(page.getByRole("heading", { name: "Tareas del área" })).toBeVisible();
    await expect(dialogo).toHaveCount(0);
  });
});
