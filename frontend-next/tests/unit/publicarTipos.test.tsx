// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { PantallaPublicar } from "@/features/publicar/PantallaPublicar";
import { pestanasPublicar, type PestanaPublicar } from "@/features/publicar/pestanas";
import type { PublicacionPermitida, Rol, Sector, UsuarioActual } from "@/lib/tipos";
import { crearStoreSesion, StoreSesionContext } from "@/stores/usuario";

const falsos = vi.hoisted(() => ({ porVencer: vi.fn(), publicados: vi.fn() }));

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));
vi.mock("@/lib/api", () => ({ api: { avisos: { porVencer: falsos.porVencer, publicados: falsos.publicados } } }));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const area = (id: number, nombre: string): Sector => ({
  id,
  codigo: `AREA_${id}`,
  nombre,
  descripcion: null,
  tipo: "ASISTENCIAL",
  grupo: null,
  seleccionable: true,
  referente: null,
  integrantes: 0,
});
const NEURO = area(1, "Neurorehabilitación · Adultos");
const TRAUMA = area(2, "Traumatología");
const SECTORES = [NEURO, TRAUMA];

const centro = (tipo: PublicacionPermitida["tipo"]): PublicacionPermitida => ({ tipo, etiqueta: tipo, alcance: "CENTRO" });
const suArea = (tipo: PublicacionPermitida["tipo"]): PublicacionPermitida => ({ tipo, etiqueta: tipo, alcance: "AREA" });

function persona(rol: Rol, publicacion: PublicacionPermitida[], permisos: UsuarioActual["permisos"] = []): UsuarioActual {
  return {
    id: 1,
    usuario: "persona",
    nombre: "Persona",
    apellido: "De prueba",
    puesto: "Puesto",
    rol,
    rolEtiqueta: rol,
    vista: "COMPLETA",
    sector: { id: NEURO.id, codigo: NEURO.codigo, nombre: NEURO.nombre },
    permisos,
    facultades: [],
    publicacion,
    debeCambiarPassword: false,
    areaConfirmada: true,
  };
}

const REFERENTE = [suArea("NOVEDAD"), suArea("URGENTE"), suArea("EVENTO"), suArea("REUNION")];

function abrir(usuario: UsuarioActual, pestanaInicial: PestanaPublicar = "aviso") {
  return render(
    <StoreSesionContext.Provider value={crearStoreSesion(usuario)}>
      <PantallaPublicar sectores={SECTORES} pestanaInicial={pestanaInicial} />
    </StoreSesionContext.Provider>,
  );
}

const pestanas = () => screen.getAllByRole("tab").map((t) => t.textContent);
const tipos = (leyenda: string) =>
  within(screen.getByRole("group", { name: leyenda }))
    .getAllByRole("radio")
    .map((r) => (r as HTMLInputElement).value);
const destinos = () =>
  within(screen.getByRole("group", { name: "¿Para quién?" }))
    .getAllByRole("checkbox")
    .map((c) => c.parentElement?.textContent?.trim());

describe("Publicar: selector de tipos filtrado", () => {
  it("Administración con su facultad ve solo «Cambio de horario», para todo el Centro o las áreas que elija", () => {
    abrir(persona("ADMINISTRATIVO", [centro("CAMBIO_HORARIO")]));

    expect(pestanas()).toEqual(["Aviso", "Publicados"]);
    expect(tipos("Tipo de aviso")).toEqual(["CAMBIO_HORARIO"]);
    expect(screen.getByRole("radio", { name: "Cambio de horario" })).toHaveProperty("checked", true);
    expect(destinos()).toEqual([NEURO.nombre, TRAUMA.nombre]);
    expect(screen.getByText("Sin marcar ninguno = todo el Centro.")).toBeTruthy();
  });

  it("el referente sin facultad no ve «Cambio de horario» y publica solo para su área", () => {
    abrir(persona("REFERENTE", REFERENTE));

    expect(pestanas()).toEqual(["Aviso", "Evento", "Publicados"]);
    expect(tipos("Tipo de aviso")).toEqual(["NOVEDAD", "URGENTE"]);
    expect(screen.queryByRole("radio", { name: "Cambio de horario" })).toBeNull();
    expect(destinos()).toEqual([NEURO.nombre]);
    expect(screen.getByRole("heading", { level: 1 }).parentElement?.textContent).toContain(
      `Como referente publicás para ${NEURO.nombre}`,
    );
  });

  it("el referente con la facultad de urgentes elige áreas para el urgente y solo la suya para la novedad", () => {
    abrir(persona("REFERENTE", [suArea("NOVEDAD"), centro("URGENTE"), suArea("EVENTO"), suArea("REUNION")]));

    expect(destinos()).toEqual([NEURO.nombre]);
    fireEvent.click(screen.getByRole("radio", { name: "Urgente" }));
    expect(destinos()).toEqual([NEURO.nombre, TRAUMA.nombre]);
    fireEvent.click(screen.getByRole("radio", { name: "Novedad" }));
    expect(destinos()).toEqual([NEURO.nombre]);
  });

  it("docencia solo ve Capacitación en Evento, aunque se pida la pestaña Aviso", () => {
    abrir(persona("PROFESIONAL", [centro("CAPACITACION")]), "aviso");

    expect(pestanas()).toEqual(["Evento", "Publicados"]);
    expect(screen.getByRole("tab", { name: "Evento" }).getAttribute("aria-selected")).toBe("true");
    expect(tipos("Tipo de evento")).toEqual(["CAPACITACION"]);
  });

  it("quien modera sin publicar solo tiene la pestaña Publicados", async () => {
    falsos.porVencer.mockResolvedValue([]);
    falsos.publicados.mockResolvedValue([]);
    abrir(persona("COMUNICACION", [], ["MODERAR_AVISOS", "VER_LECTURAS"]), "aviso");

    expect(pestanas()).toEqual(["Publicados"]);
    await waitFor(() => expect(screen.getByText("No hay avisos vigentes.")).toBeTruthy());
    expect(screen.queryByRole("form", { name: "Publicar aviso" })).toBeNull();
  });

  it("un tipo que no le corresponde no pasa del formulario (lo valida igual el backend)", () => {
    abrir(persona("ADMINISTRATIVO", [centro("CAMBIO_HORARIO")]));
    const radio = screen.getByRole("radio", { name: "Cambio de horario" }) as HTMLInputElement;
    // Alguien cambia el valor a mano: el schema lo frena con el mismo mensaje que el 403 del backend.
    radio.value = "NOVEDAD";
    fireEvent.change(screen.getByRole("textbox", { name: "Título" }), { target: { value: "Título" } });
    fireEvent.change(screen.getByRole("textbox", { name: "Texto" }), { target: { value: "Texto" } });
    fireEvent.submit(screen.getByRole("form", { name: "Publicar aviso" }));
    return waitFor(() =>
      expect(screen.getByText(/No podés publicar «Novedad»/)).toBeTruthy(),
    );
  });
});

describe("pestanasPublicar", () => {
  it("Aviso y Evento según los tipos; Publicados siempre", () => {
    expect(pestanasPublicar([])).toEqual(["publicados"]);
    expect(pestanasPublicar(undefined)).toEqual(["publicados"]);
    expect(pestanasPublicar([{ tipo: "URGENTE" }])).toEqual(["aviso", "publicados"]);
    expect(pestanasPublicar([{ tipo: "REUNION" }, { tipo: "NOVEDAD" }])).toEqual(["aviso", "evento", "publicados"]);
  });
});
