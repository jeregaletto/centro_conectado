import { expect, test, type Browser, type Page } from "@playwright/test";

import { capturar, ingresar, PASSWORD } from "./ayudas";

/**
 * Cambiar la propia área pide el código de acceso del área nueva (el mismo de «Ver otra área») y solo se puede
 * una vez cada 24 h. Para que el escenario se pueda repetir sin tocar a los usuarios de demo, Dirección crea una
 * persona administrativa nueva y al final la desactiva. Maestranza (vista simple) no ve el enlace: ver maestranza.spec.
 */
test.use({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });

const CODIGO_DEMO = "123CENTRO";
const CLAVE_INICIAL = "Inicial2026!";
const ADMINISTRACION = "Administración y recepción";
const TECNICO = "Personal técnico";
const MANTENIMIENTO = "Mantenimiento y maestranza";

type Sector = { id: number; nombre: string };

async function sesionDeDireccion(browser: Browser): Promise<Page> {
  const pagina = await (await browser.newContext()).newPage();
  await ingresar(pagina, "direccion");
  return pagina;
}

test.describe("cambiar de área (celular, 390×844)", () => {
  test("la primera confirmación no pide código; el cambio por URL sí, y el botón nunca queda cargando", async ({ page, browser }) => {
    const direccion = await sesionDeDireccion(browser);
    const sectores = (await (await direccion.request.get("/api/proxy/sectores")).json()) as Sector[];
    const id = (nombre: string) => sectores.find((s) => s.nombre === nombre)!.id;
    const usuario = `e2e.area.${Date.now().toString(36)}`;
    const alta = await direccion.request.post("/api/proxy/admin/usuarios", {
      data: {
        usuario,
        nombre: "Prueba",
        apellido: "Cambio de área",
        puesto: "Recepcionista",
        rol: "ADMINISTRATIVO",
        sectorId: id(ADMINISTRACION),
        passwordInicial: CLAVE_INICIAL,
      },
    });
    expect(alta.status()).toBe(201);
    const { id: usuarioId } = (await alta.json()) as { id: number };

    try {
      // Primer ingreso: contraseña nueva y después el área.
      await page.goto("/login");
      await page.getByLabel("DNI o usuario").fill(usuario);
      await page.getByLabel("Contraseña", { exact: true }).fill(CLAVE_INICIAL);
      await page.getByRole("button", { name: "Ingresar" }).click();
      await page.getByLabel("Contraseña que te dieron").fill(CLAVE_INICIAL);
      await page.getByLabel("Contraseña nueva").fill(PASSWORD);
      await page.getByRole("button", { name: "Guardar y entrar" }).click();
      await page.waitForURL("**/elegir-area");

      // Exento: confirmar el área que le cargaron no pide código.
      await page.getByRole("button", { name: "Confirmar mi área" }).click();
      await page.waitForURL("**/inicio");
      await expect(page.getByRole("dialog")).toHaveCount(0);

      // El backend exige el código aunque se saltee la pantalla.
      const sinCodigo = await page.request.put("/api/session/area", { data: { sectorId: id(TECNICO) } });
      expect(sinCodigo.status()).toBe(403);
      expect(((await sinCodigo.json()) as { mensaje: string }).mensaje).toBe(
        "Para cambiar de área ingresá el código de acceso del área nueva.",
      );

      // Mi puesto no ofrece Cambiar de área: dice que se lo pida a su referente.
      const barra = page.getByRole("navigation", { name: "Navegación principal" });
      await barra.getByRole("link", { name: "Mi puesto" }).click();
      await page.waitForURL("**/mi-puesto");
      await expect(page.getByText(`Tu área: ${ADMINISTRACION}`)).toBeVisible();
      await expect(page.getByRole("link", { name: "Cambiar de área" })).toHaveCount(0);
      await expect(page.getByText("Para cambiar de área, pedíselo a tu referente.")).toBeVisible();

      // /elegir-area igual se puede abrir por URL: ahí el que decide es el backend, que exige el código.
      await page.goto("/elegir-area");

      const guardar = page.getByRole("button", { name: "Guardar mi área" });
      await page.getByRole("radio", { name: new RegExp(TECNICO) }).check();
      await guardar.click();

      const dialogo = page.getByRole("dialog", { name: `Cambiarte a ${TECNICO}` });
      await expect(dialogo).toBeVisible();
      if (process.env.MODO_DEMO === "true") await expect(dialogo.getByText(CODIGO_DEMO)).toBeVisible();
      const campo = dialogo.getByLabel("Código de acceso");
      const enviar = dialogo.getByRole("button", { name: "Cambiar de área" });

      // Código malo: el mensaje del backend, sin cambiar nada, y se puede reintentar.
      await campo.fill("NOESESTE");
      await enviar.click();
      await expect(dialogo.getByText("El código de acceso no es válido. Pedíselo a tu referente.").first()).toBeVisible();
      await expect(enviar).toBeEnabled();
      await capturar(page, "cambio-de-area-codigo-malo");

      await campo.fill(CODIGO_DEMO);
      await enviar.click();
      await page.waitForURL("**/mi-puesto");
      await expect(page.getByText(`Tu área: ${TECNICO}`)).toBeVisible();

      // Segunda visita (por URL): el botón no arrastra el «cargando» de la anterior.
      await page.goto("/elegir-area");
      await expect(guardar).not.toHaveAttribute("aria-busy", "true");
      await page.getByRole("radio", { name: new RegExp(MANTENIMIENTO) }).check();
      await expect(guardar).toBeEnabled();
      await guardar.click();

      // Ya cambió hoy: el mensaje del backend con la fecha en que puede volver a cambiar, y el cuadro se puede cerrar.
      const otraVez = page.getByRole("dialog", { name: `Cambiarte a ${MANTENIMIENTO}` });
      await otraVez.getByLabel("Código de acceso").fill(CODIGO_DEMO);
      await otraVez.getByRole("button", { name: "Cambiar de área" }).click();
      await expect(otraVez.getByText(/Ya cambiaste de área hace poco\. Vas a poder cambiarla de nuevo el/).first()).toBeVisible();
      await expect(otraVez.getByRole("button", { name: "Cambiar de área" })).toBeEnabled();
      await capturar(page, "cambio-de-area-limite-diario");
      await otraVez.getByRole("button", { name: "Cancelar" }).click();
      await expect(page.getByRole("dialog")).toHaveCount(0);
      await expect(guardar).toBeEnabled();
      await expect(guardar).not.toHaveAttribute("aria-busy", "true");
    } finally {
      // La persona de prueba no queda activa en la demo.
      const baja = await direccion.request.put(`/api/proxy/admin/usuarios/${usuarioId}`, {
        data: {
          nombre: "Prueba",
          apellido: "Cambio de área",
          puesto: "Recepcionista",
          rol: "ADMINISTRATIVO",
          sectorId: id(ADMINISTRACION),
          activo: false,
        },
      });
      expect(baja.ok()).toBeTruthy();
      await direccion.context().close();
    }
  });
});
