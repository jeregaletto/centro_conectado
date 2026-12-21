import { expect, test } from "@playwright/test";

import { capturar, ingresar } from "./ayudas";

const BLOQUEADA = "Esta área requiere código de acceso";
const INVALIDO = "El código de acceso no es válido. Pedíselo a tu referente.";

const REUNION_GESTION = "Reunión del equipo de gestión";

test.describe("terapista (profesional)", () => {
  test("barra fija, accesos sin Publicar ni Gestión y la Agenda de su sector", async ({ page }) => {
    await ingresar(page, "terapista");
    const barra = page.getByRole("navigation", { name: "Navegación principal" });
    await expect(barra.getByRole("link")).toHaveText(["Inicio", "Mi puesto", "Agenda", "Biblioteca", "Equipo"]);
    const accesos = page.getByRole("navigation", { name: "Accesos" });
    // En orden; Pedidos y Buzón pueden llevar su contador delante del nombre.
    await expect(accesos.getByRole("link")).toHaveText([/Pedidos/, /Buzón/, /^Mi cuenta/]);
    await capturar(page, "terapista-inicio");

    // Agenda: «Mi sector» por defecto, con el ateneo de su área. La reunión del equipo de gestión no le llega,
    // ni con «Todo el Centro».
    await barra.getByRole("link", { name: "Agenda" }).click();
    await page.waitForURL("**/agenda");
    await expect(barra.getByRole("link", { name: "Agenda" })).toHaveAttribute("aria-current", "page");
    await expect(page.getByRole("radio", { name: "Mi sector" })).toBeChecked();
    // Solo lo visible: con Cache Components, Next deja la pantalla anterior (Inicio, con la agenda de hoy) oculta
    // en el DOM.
    const visible = (texto: string | RegExp) => page.getByText(texto).filter({ visible: true });
    await expect(visible(/Ateneo: novedades en rehabilitación de la marcha/)).toBeVisible();
    await expect(visible(/Capacitación: lavado de manos/)).toHaveCount(0);
    await capturar(page, "terapista-agenda-sector");
    await page.getByText("Todo el Centro", { exact: true }).click();
    await expect(visible(/Capacitación: lavado de manos/)).toBeVisible();
    await expect(page.getByText(REUNION_GESTION)).toHaveCount(0);
    await capturar(page, "terapista-agenda-centro");

    // El filtro lo aplica el backend: aunque lo pida directo, no recibe la reunión de gestión.
    // (Sin fechas, el backend trae de hoy a 7 días: incluye el próximo miércoles.)
    const res = await page.request.get("/api/proxy/agenda?alcance=CENTRO");
    expect(res.ok()).toBeTruthy();
    const eventos = (await res.json()) as { titulo: string; soloReferentes: boolean }[];
    expect(eventos.length).toBeGreaterThan(0);
    expect(eventos.filter((e) => e.soloReferentes || e.titulo === REUNION_GESTION)).toEqual([]);

    // Publicar y Gestión no son para este rol: vuelve a Inicio.
    await page.goto("/publicar");
    await expect(page).toHaveURL(/\/inicio$/);
  });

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
