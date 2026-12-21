// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { FacultadesUsuario } from "@/features/gestion/FacultadesUsuario";
import { SelectorDemo } from "@/features/login/SelectorDemo";
import { publicacionDemo, USUARIOS_DEMO } from "@/features/login/demo";
import { ApiError } from "@/lib/api/errores";
import { FACULTADES, LISTA_FACULTADES, mensajeNoPermitido } from "@/lib/facultades";
import type { UsuarioAdmin } from "@/lib/tipos";

const falsos = vi.hoisted(() => ({ asignarFacultades: vi.fn(), auditoriaFacultades: vi.fn() }));

vi.mock("@/lib/api", () => ({
  api: { admin: { asignarFacultades: falsos.asignarFacultades, auditoriaFacultades: falsos.auditoriaFacultades } },
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const CARLA: UsuarioAdmin = {
  id: 7,
  usuario: "administracion",
  nombre: "Carla",
  apellido: "Núñez",
  email: null,
  telefono: null,
  interno: null,
  puesto: "Administrativa",
  rol: "ADMINISTRATIVO",
  sector: { id: 3, codigo: "ADMINISTRACION", nombre: "Administración y recepción" },
  activo: true,
  debeCambiarPassword: false,
  creadoEn: "2026-12-20T10:00:00",
  facultades: ["PUBLICA_CAMBIOS_HORARIO"],
};

const casilla = (etiqueta: string) => screen.getByRole("checkbox", { name: etiqueta }) as HTMLInputElement;

describe("Gestión → Usuarios: checkboxes de facultades", () => {
  it("muestra las cuatro facultades con lo que habilita cada una, y marca las que tiene", () => {
    render(<FacultadesUsuario u={CARLA} alGuardar={() => {}} />);

    const grupo = screen.getByRole("group", { name: "Facultades de publicación" });
    expect(within(grupo).getAllByRole("checkbox")).toHaveLength(4);
    for (const f of LISTA_FACULTADES) {
      const c = casilla(FACULTADES[f].etiqueta);
      expect(c.checked).toBe(f === "PUBLICA_CAMBIOS_HORARIO");
      // La explicación queda asociada a la casilla (lector de pantalla).
      const ayuda = document.getElementById(c.getAttribute("aria-describedby") ?? "");
      expect(ayuda?.textContent).toBe(FACULTADES[f].descripcion);
    }
    expect(screen.getByRole("button", { name: "Guardar facultades" })).toHaveProperty("disabled", true);
  });

  it("guarda exactamente las marcadas, en el orden del backend, y avisa el cambio", async () => {
    const alGuardar = vi.fn();
    falsos.asignarFacultades.mockResolvedValue({ ...CARLA, facultades: ["PUBLICA_CAPACITACIONES", "PUBLICA_URGENTES"] });
    render(<FacultadesUsuario u={CARLA} alGuardar={alGuardar} />);

    fireEvent.click(casilla("Publica urgentes"));
    fireEvent.click(casilla("Publica cambios de horario"));
    fireEvent.click(casilla("Publica capacitaciones"));
    const guardar = screen.getByRole("button", { name: "Guardar facultades" });
    expect(guardar).toHaveProperty("disabled", false);
    fireEvent.click(guardar);

    await waitFor(() => expect(alGuardar).toHaveBeenCalled());
    expect(falsos.asignarFacultades).toHaveBeenCalledWith(7, ["PUBLICA_CAPACITACIONES", "PUBLICA_URGENTES"]);
    expect(alGuardar.mock.calls[0][0].facultades).toEqual(["PUBLICA_CAPACITACIONES", "PUBLICA_URGENTES"]);
  });

  it("si el backend lo rechaza, muestra su mensaje", async () => {
    falsos.asignarFacultades.mockRejectedValue(new ApiError(403, "Solo Dirección puede modificar usuarios de Dirección"));
    render(<FacultadesUsuario u={CARLA} alGuardar={() => {}} />);

    fireEvent.click(casilla("Publica urgentes"));
    fireEvent.click(screen.getByRole("button", { name: "Guardar facultades" }));

    await waitFor(() => expect(screen.getByRole("alert").textContent).toContain("Solo Dirección puede modificar"));
  });

  it("el historial dice quién asignó o quitó cada facultad", async () => {
    falsos.auditoriaFacultades.mockResolvedValue([
      { id: 2, facultad: "PUBLICA_URGENTES", accion: "QUITADA", actorId: 1, actor: "Laura Méndez", fecha: "2026-12-20T11:00:00" },
      { id: 1, facultad: "PUBLICA_URGENTES", accion: "ASIGNADA", actorId: 1, actor: "Laura Méndez", fecha: "2026-12-20T10:00:00" },
    ]);
    render(<FacultadesUsuario u={CARLA} alGuardar={() => {}} />);

    const boton = screen.getByRole("button", { name: "Ver historial" });
    fireEvent.click(boton);

    const lista = await screen.findByRole("list", { name: "Historial de facultades de Carla" });
    const lineas = within(lista).getAllByRole("listitem").map((li) => li.textContent);
    expect(lineas[0]).toMatch(/^Quitada: Publica urgentes · por Laura Méndez/);
    expect(lineas[1]).toMatch(/^Asignada: Publica urgentes · por Laura Méndez/);
    expect(screen.getByRole("button", { name: "Ocultar historial" }).getAttribute("aria-expanded")).toBe("true");
    expect(falsos.auditoriaFacultades).toHaveBeenCalledWith(7);
  });
});

describe("selector demo del login: facultades en cada tarjeta", () => {
  it("cada tarjeta muestra las facultades del DataSeeder", () => {
    render(<SelectorDemo usuarios={USUARIOS_DEMO} alElegir={() => {}} />);

    expect(screen.getByRole("button", { name: /Carla Núñez/ }).textContent).toContain("Publica cambios de horario");
    expect(screen.getByRole("button", { name: /Pablo Ríos/ }).textContent).toContain("Publica novedades y protocolos");
    expect(screen.getByRole("button", { name: /Lucía Herrera/ }).textContent).toContain("Publica capacitaciones");
    expect(screen.getByRole("button", { name: /Diego Sosa/ }).textContent).not.toContain("Publica");
  });
});

describe("espejos del backend", () => {
  it("el mensaje del 403 es el de PublicacionNoPermitidaException", () => {
    expect(mensajeNoPermitido("CAPACITACION")).toBe(
      "No podés publicar «Capacitación». Lo habilita la facultad «Publica capacitaciones», que asigna Gestión.",
    );
  });

  it("la vista previa sin servidor calcula lo mismo que ReglasPublicacion", () => {
    const resumen = (p: ReturnType<typeof publicacionDemo>) => p.map((x) => `${x.tipo}:${x.alcance}`);
    expect(resumen(publicacionDemo("ADMINISTRATIVO", ["PUBLICA_CAMBIOS_HORARIO"]))).toEqual(["CAMBIO_HORARIO:CENTRO"]);
    expect(resumen(publicacionDemo("REFERENTE", []))).toEqual([
      "NOVEDAD:AREA",
      "URGENTE:AREA",
      "EVENTO:AREA",
      "REUNION:AREA",
      "ATENEO:AREA",
    ]);
    expect(resumen(publicacionDemo("COMUNICACION", []))).toEqual([]);
    expect(publicacionDemo("DIRECCION", [])).toHaveLength(7);
  });
});
