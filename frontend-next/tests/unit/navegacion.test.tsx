// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { NavegacionPrincipal } from "@/components/ui/NavegacionPrincipal";
import type { Rol, Vista } from "@/lib/tipos";

import { conSesion, persona } from "./soporte";

const ruta = vi.hoisted(() => ({ actual: "/inicio" }));
vi.mock("next/navigation", () => ({ usePathname: () => ruta.actual }));

afterEach(() => cleanup());

function abrir(rol: Rol, pathname: string, vista: Vista = "COMPLETA") {
  ruta.actual = pathname;
  render(conSesion(persona(rol, { vista }), <NavegacionPrincipal />));
  return within(screen.getByRole("navigation", { name: "Navegación principal" }));
}

const textos = (nav: ReturnType<typeof abrir>) => nav.getAllByRole("link").map((l) => l.textContent);

describe("Navegación principal", () => {
  it.each<Rol>(["DIRECCION", "COMUNICACION", "REFERENTE", "PROFESIONAL", "ADMINISTRATIVO"])(
    "%s ve la barra fija de 5 ítems, sin «Más»",
    (rol) => {
      const nav = abrir(rol, "/inicio");
      expect(textos(nav)).toEqual(["Inicio", "Mi puesto", "Agenda", "Biblioteca", "Equipo"]);
      expect(nav.queryByRole("link", { name: /más/i })).toBeNull();
    },
  );

  it("cada ítem lleva a su pantalla", () => {
    const nav = abrir("PROFESIONAL", "/inicio");
    const hrefs = nav.getAllByRole("link").map((l) => l.getAttribute("href"));
    expect(hrefs).toEqual(["/inicio", "/mi-puesto", "/agenda", "/biblioteca", "/equipo"]);
  });

  it("marca con aria-current solo la pantalla actual (también en subrutas)", () => {
    const nav = abrir("REFERENTE", "/equipo");
    expect(nav.getByRole("link", { name: "Equipo" }).getAttribute("aria-current")).toBe("page");
    const marcados = nav.getAllByRole("link").filter((l) => l.getAttribute("aria-current") === "page");
    expect(marcados).toHaveLength(1);
  });

  it("en una pantalla que se abre desde Inicio (Pedidos) no marca ninguna", () => {
    const nav = abrir("PROFESIONAL", "/pedidos/12");
    expect(nav.getAllByRole("link").some((l) => l.hasAttribute("aria-current"))).toBe(false);
  });

  it("maestranza conserva sus 4 botones grandes", () => {
    const nav = abrir("MAESTRANZA", "/pedidos", "SIMPLE");
    expect(textos(nav)).toEqual(["Inicio", "Mi puesto", "Pedidos", "Buzón"]);
    expect(nav.getByRole("link", { name: "Pedidos" }).getAttribute("aria-current")).toBe("page");
  });

  it("hay un solo landmark de navegación principal", () => {
    abrir("DIRECCION", "/agenda");
    expect(screen.getAllByRole("navigation", { name: "Navegación principal" })).toHaveLength(1);
  });
});
