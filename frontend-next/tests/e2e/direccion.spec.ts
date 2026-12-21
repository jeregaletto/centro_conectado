import { expect, test } from "@playwright/test";

import { badge, borrarAvisos, capturar, contadorBackend, ingresar, pantallaSinErrores, unico } from "./ayudas";

const RUTAS = [
  "/inicio",
  "/agenda",
  "/mi-puesto",
  "/pedidos",
  "/buzon",
  "/equipo",
  "/biblioteca",
  "/publicar",
  "/gestion",
  "/mas",
  "/notificaciones",
] as const;

test.describe("direccion", () => {
  const titulo = unico("Aviso de prueba e2e");

  test.afterAll(async ({ browser }) => {
    const page = await browser.newPage();
    await ingresar(page, "direccion");
    await borrarAvisos(page, [titulo]);
    await page.close();
  });

  test("recorre todas las rutas accesibles", async ({ page }) => {
    const errores: string[] = [];
    page.on("pageerror", (e) => errores.push(`${page.url()}: ${e.message}`));
    page.on("console", (m) => {
      if (m.type() === "error") errores.push(`${page.url()}: ${m.text()}`);
    });
    await ingresar(page, "direccion");

    for (const ruta of RUTAS) {
      await page.goto(ruta);
      await expect(page).toHaveURL(new RegExp(`${ruta}(\\?|$)`));
      await pantallaSinErrores(page);
      await capturar(page, `direccion${ruta.replaceAll("/", "-")}`);
    }

    // Barra fija, igual para toda la vista completa; lo demás se abre desde Inicio.
    await page.goto("/inicio");
    const barra = page.getByRole("navigation", { name: "Navegación principal" });
    await expect(barra.getByRole("link")).toHaveText(["Inicio", "Mi puesto", "Agenda", "Biblioteca", "Equipo"]);
    await expect(barra.getByRole("link", { name: "Inicio" })).toHaveAttribute("aria-current", "page");
    const accesos = page.getByRole("navigation", { name: "Accesos" });
    // En orden; Pedidos y Buzón pueden llevar su contador delante del nombre.
    await expect(accesos.getByRole("link")).toHaveText([/Pedidos/, /Buzón/, /^Publicar/, /^Gestión/, /^Mi cuenta/]);

    // Las rutas viejas siguen funcionando: Quién es quién ahora es Equipo.
    await page.goto("/quien-es-quien");
    await expect(page).toHaveURL(/\/equipo$/);
    await expect(barra.getByRole("link", { name: "Equipo" })).toHaveAttribute("aria-current", "page");

    // Equipo: organigrama (la imagen y la estructura en texto), directorio y a quién acudir.
    await expect(page.getByRole("img", { name: /organigrama/i })).toBeVisible();
    for (const [nombre, archivo] of [
      ["Directorio", "direccion-equipo-directorio"],
      ["A quién acudir", "direccion-equipo-acudir"],
    ] as const) {
      await page.getByRole("tab", { name: nombre }).click();
      await expect(page.getByRole("tabpanel", { name: nombre })).toBeVisible();
      await pantallaSinErrores(page);
      await capturar(page, archivo);
    }

    // Agenda: «Mi sector» por defecto; Dirección ve la reunión del equipo de gestión de los miércoles.
    await page.goto("/agenda");
    await expect(page.getByRole("radio", { name: "Mi sector" })).toBeChecked();
    // Los radios están ocultos a la vista (sr-only) con aspecto de botón: se elige por la etiqueta, como una persona.
    await page.getByText("Todo el Centro", { exact: true }).click();
    await expect(page.getByRole("radio", { name: "Todo el Centro" })).toBeChecked();
    await expect(page.getByText(/Reunión del equipo de gestión/).filter({ visible: true }).first()).toBeVisible();
    await pantallaSinErrores(page);
    await capturar(page, "direccion-agenda-centro");

    // Gestión: las cuatro pestañas.
    await page.goto("/gestion");
    for (const nombre of ["Buzón", "Tareas", "Pedidos", "Usuarios"]) {
      await page.getByRole("tab", { name: nombre }).click();
      await pantallaSinErrores(page);
    }

    // Detalle de un pedido (el tablero de Dirección los ve todos).
    const res = await page.request.get("/api/proxy/pedidos/todos");
    const pedidos = (await res.json()) as { id: number }[];
    expect(pedidos.length).toBeGreaterThan(0);
    await page.goto(`/pedidos/${pedidos[0].id}`);
    await pantallaSinErrores(page);
    await expect(page.getByRole("heading", { name: "Historial" })).toBeVisible();
    await capturar(page, "direccion-pedidos-detalle");

    // Los PDF de la biblioteca se abren solo por el endpoint con permisos (vía el proxy), nunca como archivo público.
    const docs = (await (await page.request.get("/api/proxy/biblioteca")).json()) as {
      id: number;
      url: string;
      tienePdf: boolean;
    }[];
    const conPdf = docs.filter((d) => d.tienePdf);
    expect(conPdf.length).toBeGreaterThan(0);
    for (const d of conPdf) {
      const r = await page.request.get(`/api/proxy/biblioteca/documentos/${d.id}/pdf`);
      expect(r.status(), d.url).toBe(200);
      expect(r.headers()["content-type"]).toContain("application/pdf");
      expect(r.headers()["cache-control"]).toBe("private, no-store");
      // El archivo ya no está en public/: Next no lo sirve aunque se conozca la ruta.
      const publico = await page.request.get(d.url, { maxRedirects: 0 });
      expect(publico.headers()["content-type"] ?? "", d.url).not.toContain("application/pdf");
      expect(publico.status(), d.url).not.toBe(200);
    }

    expect(errores, "errores de JavaScript o de red en la consola").toEqual([]);
  });

  test("crea un aviso, lo ve en Inicio, maestranza lo marca como leído y su campanita baja", async ({ page, browser }) => {
    await ingresar(page, "direccion");

    // Dirección publica un aviso para todo el Centro con confirmación de lectura.
    await page.goto("/publicar");
    const form = page.getByRole("form", { name: "Publicar aviso" });
    await form.getByLabel("Título").fill(titulo);
    await form.getByLabel("Texto").fill("Aviso creado por la prueba de punta a punta.");
    await form.getByLabel("Pedir confirmación de lectura").check();
    await form.getByRole("button", { name: "Publicar aviso" }).click();
    await expect(page.getByRole("status").getByText("Aviso publicado")).toBeVisible();
    await expect(page.getByRole("tab", { name: "Publicados" })).toHaveAttribute("aria-selected", "true");

    // Lo ve en Inicio.
    await page.goto("/inicio");
    await expect(page.getByRole("article").filter({ hasText: titulo })).toBeVisible();

    // Maestranza, en otro navegador.
    const ctx = await browser.newContext();
    const m = await ctx.newPage();
    await ingresar(m, "maestranza");
    const antes = await contadorBackend(m);
    expect(antes).toBeGreaterThan(0);
    await expect(badge(m)).toHaveAttribute("data-valor", String(antes));

    const aviso = m.getByRole("article").filter({ hasText: titulo });
    await expect(aviso).toBeVisible();
    await aviso.getByRole("button", { name: "Marcar como leído" }).click();
    await expect(aviso.getByText("Leído", { exact: true })).toBeVisible();

    // La campanita baja en pantalla y en el backend.
    await expect(badge(m)).toHaveAttribute("data-valor", String(antes - 1));
    expect(await contadorBackend(m)).toBe(antes - 1);
    await ctx.close();
  });
});
