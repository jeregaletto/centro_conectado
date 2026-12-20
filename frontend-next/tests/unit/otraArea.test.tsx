// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

import { SelectorOtraArea, VistaAreaAjena, type Desbloqueos } from "@/features/mi-puesto/OtraArea";
import { ApiError } from "@/lib/api/errores";
import type { AvanceUsuario, Sector, TareaPuesto } from "@/lib/tipos";

const falsos = vi.hoisted(() => ({ tareasSector: vi.fn(), avanceSector: vi.fn(), desbloquearArea: vi.fn() }));

vi.mock("@/lib/api", () => ({
  api: { puesto: { tareasSector: falsos.tareasSector, avanceSector: falsos.avanceSector } },
}));
vi.mock("@/features/gestion/accesoArea", async () => ({
  ...(await vi.importActual<typeof import("@/features/gestion/accesoArea")>("@/features/gestion/accesoArea")),
  desbloquearArea: falsos.desbloquearArea,
}));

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
const PROPIA = area(1, "Neurorehabilitación · Adultos");
const TRAUMA = area(2, "Traumatología");

const TAREAS: TareaPuesto[] = [
  {
    id: 10,
    sector: { id: 2, codigo: "AREA_2", nombre: "Traumatología" },
    puesto: null,
    titulo: "Preparar los boxes del turno",
    descripcion: null,
    icono: "check",
    frecuencia: "DIARIA",
    orden: 1,
    activa: true,
  },
];
const AVANCE: AvanceUsuario[] = [
  {
    usuario: { id: 5, nombre: "Ana Torres", puesto: "Kinesióloga", sector: "Traumatología", telefono: null, interno: null, email: null },
    avance: { hechas: 1, total: 2, porcentaje: 50 },
  },
];

const BLOQUEADA = "Esta área requiere código de acceso";
const MINUTO = 60_000;

/** Lo mismo que hace PantallaMiPuesto con el estado de los desbloqueos, para probar la vista sola. */
function Prueba({ general = false, pista = null as string | null, inicial = new Map() as Desbloqueos }) {
  const [desbloqueos, setDesbloqueos] = useState<Desbloqueos>(inicial);
  const [viendo, setViendo] = useState(true);
  if (!viendo) return <p>Mi área</p>;
  return (
    <VistaAreaAjena
      area={TRAUMA}
      general={general}
      expira={desbloqueos.get(TRAUMA.id) ?? null}
      pistaCodigo={pista}
      alDesbloquear={(d) => setDesbloqueos((m) => new Map(m).set(d.sectorId, Date.parse(d.expiraEn)))}
      alPerderAcceso={() => setDesbloqueos(new Map())}
      alVolver={() => setViendo(false)}
    />
  );
}

function ingresar(codigo: string) {
  const dialogo = screen.getByRole("dialog");
  fireEvent.change(within(dialogo).getByLabelText("Código de acceso"), { target: { value: codigo } });
  fireEvent.click(within(dialogo).getByRole("button", { name: "Ver el área" }));
}

beforeAll(() => {
  HTMLDialogElement.prototype.showModal = function (this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function (this: HTMLDialogElement) {
    this.removeAttribute("open");
    this.dispatchEvent(new Event("close"));
  };
});

beforeEach(() => {
  falsos.tareasSector.mockReset().mockResolvedValue(TAREAS);
  falsos.avanceSector.mockReset().mockResolvedValue(AVANCE);
  falsos.desbloquearArea.mockReset();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("SelectorOtraArea", () => {
  it("ofrece las otras áreas y 'Mi área', sin la propia", () => {
    const alElegir = vi.fn();
    render(<SelectorOtraArea sectores={[PROPIA, TRAUMA]} propia={PROPIA.id} valor={null} alElegir={alElegir} />);
    const select = screen.getByLabelText("Ver otra área") as HTMLSelectElement;
    expect([...select.options].map((o) => o.text)).toEqual(["Mi área", "Traumatología"]);

    fireEvent.change(select, { target: { value: String(TRAUMA.id) } });
    expect(alElegir).toHaveBeenCalledWith(TRAUMA);
  });
});

describe("VistaAreaAjena", () => {
  it("sin desbloqueo no pide ni muestra nada del área: aviso y cuadro del código abierto", () => {
    render(<Prueba />);

    expect(screen.getByRole("heading", { name: BLOQUEADA })).toBeTruthy();
    expect(screen.getByRole("dialog", { name: "Ver Traumatología" }).hasAttribute("open")).toBe(true);
    expect(falsos.tareasSector).not.toHaveBeenCalled();
    expect(falsos.avanceSector).not.toHaveBeenCalled();
    expect(screen.queryByText("Preparar los boxes del turno")).toBeNull();
    // Sin modo demo, ninguna pista del código.
    expect(screen.queryByText(/Es una demo/)).toBeNull();
  });

  it("en modo demo el aviso dice el código; cerrado el cuadro, 'Ingresar código' lo vuelve a abrir", () => {
    render(<Prueba pista="CODIGO-DEMO" />);
    expect(screen.getByText("CODIGO-DEMO")).toBeTruthy();

    fireEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: "Cancelar" }));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(screen.getByRole("heading", { name: BLOQUEADA })).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Ingresar código" }));
    expect(screen.getByRole("dialog")).toBeTruthy();
  });

  it("con el código correcto muestra tareas y avance en solo lectura, con el vencimiento y la vuelta", async () => {
    falsos.desbloquearArea.mockResolvedValue({
      sectorId: TRAUMA.id,
      sectorNombre: TRAUMA.nombre,
      expiraEn: new Date(Date.now() + 30 * MINUTO).toISOString(),
    });
    render(<Prueba />);

    ingresar("CODIGO");

    expect(await screen.findByText("Preparar los boxes del turno")).toBeTruthy();
    expect(screen.getByText("Ana Torres")).toBeTruthy();
    expect(screen.getByRole("status").textContent).toContain("Viendo Traumatología (solo lectura) · vence en 30 min");
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(screen.queryByRole("button", { name: /Agregar|Quitar/ })).toBeNull();
    expect(falsos.tareasSector).toHaveBeenCalledWith(TRAUMA.id);

    fireEvent.click(screen.getByRole("button", { name: "Volver a mi área" }));
    expect(screen.getByText("Mi área")).toBeTruthy();
  });

  it("los minutos del cartel se cuentan desde el desbloqueo, aunque la vista se haya abierto antes", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    render(<Prueba />);
    // Pasa casi un minuto con el cuadro abierto, sin que el reloj de la vista se actualice.
    vi.setSystemTime(Date.now() + 55_000);
    falsos.desbloquearArea.mockResolvedValue({
      sectorId: TRAUMA.id,
      sectorNombre: TRAUMA.nombre,
      expiraEn: new Date(Date.now() + 30 * MINUTO).toISOString(),
    });

    ingresar("CODIGO");

    expect(await screen.findByText("Preparar los boxes del turno")).toBeTruthy();
    expect(screen.getByRole("status").textContent).toContain("vence en 30 min");
  });

  it("con un código incorrecto muestra el error y no pide nada del área", async () => {
    falsos.desbloquearArea.mockRejectedValue(new ApiError(403, "El código de acceso no es válido. Pedíselo a tu referente."));
    render(<Prueba />);

    ingresar("otro");

    await waitFor(() =>
      expect(screen.getByRole("alert").textContent).toBe("El código de acceso no es válido. Pedíselo a tu referente."),
    );
    expect(screen.getByRole("heading", { name: BLOQUEADA })).toBeTruthy();
    expect(falsos.tareasSector).not.toHaveBeenCalled();
  });

  it("cuando vence el desbloqueo, oculta los datos y vuelve a pedir el código", async () => {
    vi.useFakeTimers({ toFake: ["Date", "setInterval", "clearInterval"] });
    render(<Prueba inicial={new Map([[TRAUMA.id, Date.now() + 2 * MINUTO]])} />);
    await act(async () => {});
    expect(screen.getByText("Preparar los boxes del turno")).toBeTruthy();
    expect(screen.getByRole("status").textContent).toContain("vence en 2 min");

    await act(async () => {
      vi.advanceTimersByTime(2 * MINUTO + 15_000);
    });

    expect(screen.queryByText("Preparar los boxes del turno")).toBeNull();
    expect(screen.getByRole("heading", { name: BLOQUEADA })).toBeTruthy();
    expect(screen.getByRole("dialog", { name: "Ver Traumatología" })).toBeTruthy();
  });

  it("si el backend responde 403 (desbloqueo vencido o rechazado), vuelve a pedir el código sin romper la pantalla", async () => {
    falsos.tareasSector.mockRejectedValue(new ApiError(403, "Esa área no es la tuya."));
    render(<Prueba inicial={new Map([[TRAUMA.id, Date.now() + 20 * MINUTO]])} />);

    expect(await screen.findByText("Tu acceso a esta área venció. Ingresá el código de nuevo.")).toBeTruthy();
    expect(screen.getByRole("heading", { name: BLOQUEADA })).toBeTruthy();
    expect(screen.getByRole("dialog")).toBeTruthy();
    expect(screen.queryByText("Preparar los boxes del turno")).toBeNull();
  });

  it("Dirección y Calidad ven el área sin código", async () => {
    render(<Prueba general />);
    expect(await screen.findByText("Preparar los boxes del turno")).toBeTruthy();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(screen.getByRole("status").textContent).toBe("Viendo Traumatología (solo lectura)Volver a mi área");
  });
});
