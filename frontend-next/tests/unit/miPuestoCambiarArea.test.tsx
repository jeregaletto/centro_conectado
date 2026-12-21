// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { PantallaMiPuesto } from "@/features/mi-puesto/PantallaMiPuesto";
import type { MiPuesto, UsuarioActual } from "@/lib/tipos";

const falsos = vi.hoisted(() => ({ vista: "COMPLETA" as UsuarioActual["vista"] }));

vi.mock("@/stores/usuario", () => ({
  useUsuario: () => ({ vista: falsos.vista, sector: { id: 1 }, permisos: [] }) as unknown as UsuarioActual,
}));
vi.mock("@/lib/api", () => ({ api: { puesto: {} } }));
// El encabezado real trae la campanita (contador y sesión): acá alcanza con el título y el contenido.
vi.mock("@/components/ui/Encabezado", () => ({
  Encabezado: ({ titulo }: { titulo: string }) => <h1>{titulo}</h1>,
  Contenido: ({ children }: { children: ReactNode }) => <main>{children}</main>,
}));

const MI_PUESTO: MiPuesto = {
  fecha: "2026-12-21",
  puesto: "Auxiliar de limpieza",
  sector: "Mantenimiento y maestranza",
  tareas: [],
  avance: { hechas: 0, total: 0, porcentaje: 0 },
  referente: null,
  protocolos: [],
};

function pantalla() {
  render(<PantallaMiPuesto inicial={MI_PUESTO} sectores={[]} pistaCodigo={null} />);
}

describe("Mi puesto: sin enlace a Cambiar de área", () => {
  beforeEach(() => {
    falsos.vista = "COMPLETA";
  });
  afterEach(cleanup);

  // Mi puesto solo se ve con el área confirmada (el layout manda la primera elección a /elegir-area).
  it.each(["COMPLETA", "SIMPLE"] as const)("vista %s: no hay enlace, dice que se lo pida a su referente", (vista) => {
    falsos.vista = vista;
    pantalla();
    expect(screen.queryByRole("link", { name: "Cambiar de área" })).toBeNull();
    expect(document.querySelector('a[href="/elegir-area"]')).toBeNull();
    expect(screen.getByText("Para cambiar de área, pedíselo a tu referente.")).toBeTruthy();
    // Su área se sigue viendo.
    expect(screen.getByText("Tu área: Mantenimiento y maestranza")).toBeTruthy();
  });
});
