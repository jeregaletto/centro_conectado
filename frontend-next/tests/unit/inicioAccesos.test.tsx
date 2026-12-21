// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { Accesos } from "@/features/inicio/Accesos";
import { PantallaInicio } from "@/features/inicio/PantallaInicio";
import type { Inicio, PublicacionPermitida, UsuarioActual } from "@/lib/tipos";

import { conSesion, persona } from "./soporte";

const falsos = vi.hoisted(() => ({ contador: vi.fn(() => Promise.resolve({ noLeidas: 0 })) }));
vi.mock("@/lib/api", () => ({ api: { notificaciones: { contador: falsos.contador } } }));

afterEach(() => cleanup());

const suArea = (tipo: PublicacionPermitida["tipo"]): PublicacionPermitida => ({ tipo, etiqueta: tipo, alcance: "AREA" });
const centro = (tipo: PublicacionPermitida["tipo"]): PublicacionPermitida => ({ tipo, etiqueta: tipo, alcance: "CENTRO" });

const PROFESIONAL = persona("PROFESIONAL");
const REFERENTE = persona("REFERENTE", {
  permisos: ["PUBLICAR_SECTOR", "GESTIONAR_TAREAS_SECTOR"],
  publicacion: [suArea("NOVEDAD"), suArea("EVENTO")],
});
const DIRECCION = persona("DIRECCION", {
  permisos: ["PUBLICAR_GENERAL", "GESTIONAR_BUZON", "GESTIONAR_USUARIOS", "MODERAR_AVISOS"],
  publicacion: [centro("NOVEDAD")],
});
const MAESTRANZA = persona("MAESTRANZA", { vista: "SIMPLE" });

function accesos(usuario: UsuarioActual, contadores = { pedidosPendientes: 0, buzonSinResponder: null as number | null }) {
  render(<Accesos usuario={usuario} inicio={contadores} />);
  return within(screen.getByRole("navigation", { name: "Accesos" }));
}

const nombres = (nav: ReturnType<typeof accesos>) =>
  nav.getAllByRole("link").map((l) => l.getAttribute("data-acceso"));

describe("Inicio: accesos según permisos", () => {
  it("un profesional ve Pedidos, Buzón y Mi cuenta; no ve Publicar ni Gestión", () => {
    const nav = accesos(PROFESIONAL);
    expect(nombres(nav)).toEqual(["pedidos", "buzon", "mas"]);
    expect(nav.queryByRole("link", { name: /Publicar/ })).toBeNull();
    expect(nav.queryByRole("link", { name: /Gestión/ })).toBeNull();
  });

  it("un referente ve también Publicar y Gestión", () => {
    const nav = accesos(REFERENTE);
    expect(nombres(nav)).toEqual(["pedidos", "buzon", "publicar", "gestion", "mas"]);
    expect(nav.getByRole("link", { name: /Publicar/ }).getAttribute("href")).toBe("/publicar");
    expect(nav.getByRole("link", { name: /Gestión/ }).getAttribute("href")).toBe("/gestion");
  });

  it("los contadores de pendientes van en el texto del acceso", () => {
    accesos(DIRECCION, { pedidosPendientes: 2, buzonSinResponder: 3 });
    const acceso = (clave: string) => document.querySelector(`[data-acceso="${clave}"]`);
    expect(acceso("pedidos")?.textContent).toContain("2 pendientes");
    expect(acceso("buzon")?.textContent).toContain("3 sin responder");
  });

  it("sin pendientes no muestra contador", () => {
    const nav = accesos(PROFESIONAL);
    expect(nav.queryByTestId("contador-pedidos")).toBeNull();
    expect(nav.queryByTestId("contador-buzon")).toBeNull();
  });

  it("maestranza no tiene la grilla de accesos (Pedidos y Buzón están en su barra), pero sí Mi cuenta", () => {
    const inicio: Inicio = {
      fecha: "2026-12-21",
      saludo: "Buen día",
      nombre: "Persona",
      rolEtiqueta: "Maestranza",
      vista: "SIMPLE",
      fijados: [],
      novedades: [],
      agendaHoy: [],
      notificacionesNoLeidas: 0,
      pedidosPendientes: 0,
      buzonSinResponder: null,
      tareasHoy: null,
    };
    render(conSesion(MAESTRANZA, <PantallaInicio inicio={inicio} avisoResaltado={null} />));
    expect(screen.queryByRole("navigation", { name: "Accesos" })).toBeNull();
    expect(screen.getByRole("link", { name: /Mi cuenta/ }).getAttribute("href")).toBe("/mas");
  });
});
