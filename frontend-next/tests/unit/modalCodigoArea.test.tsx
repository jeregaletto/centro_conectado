// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

import { ModalCodigoArea } from "@/features/gestion/ModalCodigoArea";
import { ApiError } from "@/lib/api/errores";

const falsos = vi.hoisted(() => ({ desbloquearArea: vi.fn() }));

vi.mock("@/features/gestion/accesoArea", async () => ({
  ...(await vi.importActual<typeof import("@/features/gestion/accesoArea")>("@/features/gestion/accesoArea")),
  desbloquearArea: falsos.desbloquearArea,
}));

const AREA = { id: 7, nombre: "Neurorehabilitación · Pediátrica" };
const INVALIDO = "El código de acceso no es válido. Pedíselo a tu referente.";

beforeAll(() => {
  // jsdom no implementa showModal ni close: lo mínimo para abrir y cerrar el diálogo nativo.
  HTMLDialogElement.prototype.showModal = function (this: HTMLDialogElement) {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function (this: HTMLDialogElement) {
    this.removeAttribute("open");
    this.dispatchEvent(new Event("close"));
  };
});

beforeEach(() => {
  falsos.desbloquearArea.mockReset();
});

afterEach(cleanup);

function abrir() {
  const alDesbloquear = vi.fn();
  const alCerrar = vi.fn();
  render(<ModalCodigoArea area={AREA} alDesbloquear={alDesbloquear} alCerrar={alCerrar} />);
  return { alDesbloquear, alCerrar };
}

function ingresar(codigo: string) {
  fireEvent.change(screen.getByLabelText("Código de acceso"), { target: { value: codigo } });
  fireEvent.click(screen.getByRole("button", { name: "Ver el área" }));
}

describe("ModalCodigoArea", () => {
  it("se abre como diálogo modal con el nombre del área", () => {
    abrir();
    const dialogo = screen.getByRole("dialog", { name: `Ver ${AREA.nombre}` });
    expect(dialogo.hasAttribute("open")).toBe(true);
    expect(dialogo.textContent).toContain("solo lectura");
  });

  it("sin código no llama al servidor y pide el código", () => {
    const { alDesbloquear } = abrir();
    ingresar("   ");
    expect(screen.getByText("Ingresá el código de acceso")).toBeTruthy();
    expect(falsos.desbloquearArea).not.toHaveBeenCalled();
    expect(alDesbloquear).not.toHaveBeenCalled();
  });

  it("con el código correcto avisa el desbloqueo que devolvió el servidor", async () => {
    const desbloqueo = { sectorId: AREA.id, sectorNombre: AREA.nombre, expiraEn: "2026-12-20T14:00:00Z" };
    falsos.desbloquearArea.mockResolvedValue(desbloqueo);
    const { alDesbloquear } = abrir();

    ingresar(" CODIGO-DE-PRUEBA ");

    await waitFor(() => expect(alDesbloquear).toHaveBeenCalledWith(desbloqueo));
    expect(falsos.desbloquearArea).toHaveBeenCalledWith(AREA.id, "CODIGO-DE-PRUEBA");
  });

  it("con un código inválido muestra el error del servidor y no desbloquea nada", async () => {
    falsos.desbloquearArea.mockRejectedValue(new ApiError(403, INVALIDO));
    const { alDesbloquear } = abrir();

    ingresar("otro");

    expect(await screen.findByText(INVALIDO)).toBeTruthy();
    expect(screen.getByLabelText("Código de acceso").getAttribute("aria-invalid")).toBe("true");
    expect(alDesbloquear).not.toHaveBeenCalled();
  });

  it("después de muchos intentos muestra el 429 del servidor", async () => {
    const mensaje = "Probaste demasiados códigos. Esperá 10 minutos y volvé a intentar.";
    falsos.desbloquearArea.mockRejectedValue(new ApiError(429, mensaje));
    abrir();

    ingresar("otro");

    expect(await screen.findByText(mensaje)).toBeTruthy();
  });

  it("Cancelar cierra el diálogo y avisa", () => {
    const { alCerrar, alDesbloquear } = abrir();
    fireEvent.click(screen.getByRole("button", { name: "Cancelar" }));
    expect(alCerrar).toHaveBeenCalledOnce();
    expect(alDesbloquear).not.toHaveBeenCalled();
  });
});
