// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { PantallaAgenda } from "@/features/agenda/PantallaAgenda";
import type { AlcanceAgenda, Evento } from "@/lib/tipos";

import { conSesion, persona } from "./soporte";

const falsos = vi.hoisted(() => ({
  listar: vi.fn(),
  contador: vi.fn(() => Promise.resolve({ noLeidas: 0 })),
}));
vi.mock("@/lib/api", () => ({
  api: { agenda: { listar: falsos.listar }, notificaciones: { contador: falsos.contador } },
}));

afterEach(() => {
  cleanup();
  falsos.listar.mockReset();
});

const HOY = "2026-12-21";

const evento = (id: number, titulo: string, extra: Partial<Evento> = {}): Evento => ({
  id,
  titulo,
  descripcion: null,
  tipo: "EVENTO",
  lugar: null,
  inicio: `${HOY}T10:00:00`,
  fin: `${HOY}T11:00:00`,
  recordatorioMinutos: null,
  autor: "Persona de prueba",
  sectores: ["Neurorehabilitación · Adultos"],
  origen: "EVENTO",
  avisoId: null,
  enlace: null,
  soloLectura: false,
  todoElDia: false,
  soloReferentes: false,
  ...extra,
});

const CAMBIO: Evento = evento(0, "Nuevo horario de la mañana", {
  id: null,
  tipo: null,
  origen: "CAMBIO_HORARIO",
  avisoId: 33,
  enlace: "/inicio?aviso=33",
  soloLectura: true,
  todoElDia: true,
  inicio: `${HOY}T00:00:00`,
  fin: `${HOY}T23:59:00`,
});
const ATENEO = evento(7, "Ateneo de la marcha", { tipo: "ATENEO", inicio: `${HOY}T13:00:00`, fin: `${HOY}T14:00:00` });
const GESTION = evento(8, "Reunión del equipo de gestión", { tipo: "REUNION", sectores: [], soloReferentes: true });

function abrir(eventos: Evento[], alcanceInicial: AlcanceAgenda = "SECTOR") {
  return render(
    conSesion(
      persona("REFERENTE"),
      <PantallaAgenda hoy={HOY} desdeInicial={HOY} alcanceInicial={alcanceInicial} eventosIniciales={eventos} eventoResaltado={null} />,
    ),
  );
}

const tarjeta = (titulo: string) => screen.getByText(titulo, { exact: false }).closest("article") as HTMLElement;

describe("Agenda: filtro Mi sector / Todo el Centro", () => {
  it("arranca en «Mi sector» y no vuelve a pedir lo que ya trajo el servidor", () => {
    abrir([ATENEO]);
    expect((screen.getByRole("radio", { name: "Mi sector" }) as HTMLInputElement).checked).toBe(true);
    expect((screen.getByRole("radio", { name: "Todo el Centro" }) as HTMLInputElement).checked).toBe(false);
    expect(falsos.listar).not.toHaveBeenCalled();
  });

  it("«Todo el Centro» le pide al backend el alcance CENTRO (el filtro no se hace en el navegador)", async () => {
    falsos.listar.mockResolvedValue([evento(9, "Capacitación general", { tipo: "CAPACITACION", sectores: [] })]);
    abrir([ATENEO]);

    fireEvent.click(screen.getByRole("radio", { name: "Todo el Centro" }));

    await waitFor(() => expect(falsos.listar).toHaveBeenCalledWith(HOY, "2026-12-27", "CENTRO"));
    expect(await screen.findByText(/Capacitación general/)).toBeTruthy();
    expect(screen.getByText("Para todo el Centro", { exact: false })).toBeTruthy();

    fireEvent.click(screen.getByRole("radio", { name: "Mi sector" }));
    await waitFor(() => expect(falsos.listar).toHaveBeenLastCalledWith(HOY, "2026-12-27", "SECTOR"));
  });

  it("sin nada en «Mi sector» sugiere mirar «Todo el Centro»", () => {
    abrir([]);
    expect(screen.getByText(/Probá con «Todo el Centro»/)).toBeTruthy();
  });

  it("el ateneo se muestra con su tipo y se puede agregar al calendario", () => {
    abrir([ATENEO]);
    const t = tarjeta("Ateneo de la marcha");
    expect(t.textContent).toContain("Ateneo");
    expect(within(t).getByRole("button", { name: /Agregar a mi calendario/ })).toBeTruthy();
  });

  it("el cambio de horario aparece el día que rige, de solo lectura y enlazado a su aviso", () => {
    abrir([CAMBIO, ATENEO]);
    const t = tarjeta("Nuevo horario de la mañana");
    expect(t.textContent).toContain("Cambio de horario");
    expect(t.textContent).toContain("Empieza a regir");
    expect(within(t).getByRole("link", { name: "Ver el aviso" }).getAttribute("href")).toBe("/inicio?aviso=33");
    expect(within(t).queryByRole("button")).toBeNull();
    expect(t.id).toBe("aviso-33");
  });

  it("la reunión del equipo de gestión dice para quién es", () => {
    abrir([GESTION]);
    const t = tarjeta("Reunión del equipo de gestión");
    expect(t.textContent).toContain("Equipo de gestión");
    expect(t.textContent).toContain("Para referentes y Dirección");
  });
});
