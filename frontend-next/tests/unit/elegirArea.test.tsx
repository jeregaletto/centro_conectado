// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

import { PantallaElegirArea } from "@/features/area/PantallaElegirArea";
import { ApiError } from "@/lib/api/errores";
import type { Sector, UsuarioActual } from "@/lib/tipos";

const falsos = vi.hoisted(() => ({ elegirArea: vi.fn(), replace: vi.fn(), refresh: vi.fn() }));

vi.mock("@/features/area/sesion", () => ({ elegirArea: falsos.elegirArea }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: falsos.replace, refresh: falsos.refresh }) }));

const INVALIDO = "El código de acceso no es válido. Pedíselo a tu referente.";
const LIMITE_24H = "Ya cambiaste de área hace poco. Vas a poder cambiarla de nuevo el 22/12 a las 12:28. Si es urgente, pedíselo a tu referente";

const sector = (id: number, nombre: string): Sector => ({
  id,
  codigo: nombre.toUpperCase(),
  nombre,
  descripcion: null,
  tipo: "ASISTENCIAL",
  grupo: null,
  seleccionable: true,
  referente: null,
  integrantes: 0,
});
const MANTENIMIENTO = sector(1, "Mantenimiento y maestranza");
const TRAUMA = sector(2, "Traumatología");

function usuario(cambios: Partial<UsuarioActual> = {}): UsuarioActual {
  return {
    id: 9,
    usuario: "maestranza",
    nombre: "Rosa",
    apellido: "Benítez",
    puesto: "Auxiliar de limpieza",
    rol: "MAESTRANZA",
    rolEtiqueta: "Maestranza",
    vista: "SIMPLE",
    sector: { id: MANTENIMIENTO.id, codigo: MANTENIMIENTO.codigo, nombre: MANTENIMIENTO.nombre },
    permisos: [],
    facultades: [],
    publicacion: [],
    debeCambiarPassword: false,
    areaConfirmada: true,
    ...cambios,
  };
}

function mostrar(u: UsuarioActual, pistaCodigo: string | null = null) {
  render(<PantallaElegirArea usuario={u} sectores={[MANTENIMIENTO, TRAUMA]} pistaCodigo={pistaCodigo} />);
}

const guardar = () => screen.getByRole("button", { name: /Guardar mi área|Confirmar mi área/ });

function elegirTrauma() {
  fireEvent.click(screen.getByRole("radio", { name: /Traumatología/ }));
}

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
  falsos.elegirArea.mockReset();
  falsos.replace.mockReset();
  falsos.refresh.mockReset();
});

afterEach(cleanup);

describe("Cambiar de área: el código de acceso", () => {
  it("cambiar de área abre el cuadro del código y no llama al backend hasta tenerlo", () => {
    mostrar(usuario());
    elegirTrauma();
    fireEvent.click(guardar());

    const dialogo = screen.getByRole("dialog", { name: "Cambiarte a Traumatología" });
    expect(document.activeElement).toBe(within(dialogo).getByLabelText("Código de acceso"));
    expect(falsos.elegirArea).not.toHaveBeenCalled();
    // El botón de la pantalla no queda cargando mientras el cuadro está abierto.
    expect(guardar().hasAttribute("aria-busy")).toBe(false);
  });

  it("con el código correcto cambia de área con ese código y vuelve a Mi puesto", async () => {
    falsos.elegirArea.mockResolvedValue({ usuario: usuario() });
    mostrar(usuario());
    elegirTrauma();
    fireEvent.click(guardar());
    const dialogo = screen.getByRole("dialog", { name: "Cambiarte a Traumatología" });
    fireEvent.change(within(dialogo).getByLabelText("Código de acceso"), { target: { value: " 123CENTRO " } });
    fireEvent.click(within(dialogo).getByRole("button", { name: "Cambiar de área" }));

    await waitFor(() => expect(falsos.replace).toHaveBeenCalledWith("/mi-puesto"));
    expect(falsos.elegirArea).toHaveBeenCalledWith(TRAUMA.id, "123CENTRO");
    expect(falsos.refresh).toHaveBeenCalled();
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("un código incorrecto muestra el error del backend en el cuadro y deja reintentar", async () => {
    falsos.elegirArea.mockRejectedValueOnce(new ApiError(403, INVALIDO)).mockResolvedValueOnce({ usuario: usuario() });
    mostrar(usuario());
    elegirTrauma();
    fireEvent.click(guardar());
    const dialogo = screen.getByRole("dialog", { name: "Cambiarte a Traumatología" });
    const campo = within(dialogo).getByLabelText("Código de acceso");

    fireEvent.change(campo, { target: { value: "otro" } });
    fireEvent.click(within(dialogo).getByRole("button", { name: "Cambiar de área" }));
    await waitFor(() => expect(within(dialogo).getByRole("alert").textContent).toBe(INVALIDO));
    expect(within(dialogo).getByRole("button", { name: "Cambiar de área" }).hasAttribute("aria-busy")).toBe(false);
    expect(falsos.replace).not.toHaveBeenCalled();

    fireEvent.change(campo, { target: { value: "123CENTRO" } });
    fireEvent.click(within(dialogo).getByRole("button", { name: "Cambiar de área" }));
    await waitFor(() => expect(falsos.replace).toHaveBeenCalledWith("/mi-puesto"));
  });

  it("después de muchos códigos (429) dice a qué hora volver a probar, con el Retry-After", async () => {
    falsos.elegirArea.mockRejectedValue(new ApiError(429, "Probaste demasiados códigos.", null, 600));
    mostrar(usuario());
    elegirTrauma();
    fireEvent.click(guardar());
    const dialogo = screen.getByRole("dialog", { name: "Cambiarte a Traumatología" });
    fireEvent.change(within(dialogo).getByLabelText("Código de acceso"), { target: { value: "123CENTRO" } });
    fireEvent.click(within(dialogo).getByRole("button", { name: "Cambiar de área" }));

    await waitFor(() => expect(within(dialogo).getByRole("alert").textContent).toMatch(/Probaste demasiados códigos\. Podés volver a probar a las \d{2}:\d{2} \(en 10 min\)\./));
  });

  it("Cancelar cierra el cuadro y deja la pantalla lista para otro intento", () => {
    mostrar(usuario());
    elegirTrauma();
    fireEvent.click(guardar());
    fireEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: "Cancelar" }));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect((guardar() as HTMLButtonElement).disabled).toBe(false);
  });

  it("la pista del código aparece solo si la página la manda (MODO_DEMO=true)", () => {
    mostrar(usuario(), "123CENTRO");
    elegirTrauma();
    fireEvent.click(guardar());
    expect(within(screen.getByRole("dialog")).getByText(/Es una demo/).closest("p")?.textContent).toBe("Es una demo: el código es 123CENTRO.");
    cleanup();

    mostrar(usuario(), null);
    elegirTrauma();
    fireEvent.click(guardar());
    expect(within(screen.getByRole("dialog")).queryByText(/Es una demo/)).toBeNull();
  });
});

describe("Cambiar de área: casos exentos del código", () => {
  it("la primera elección no pide código, aunque elija otra área", async () => {
    falsos.elegirArea.mockResolvedValue({ usuario: usuario() });
    mostrar(usuario({ areaConfirmada: false }));
    elegirTrauma();
    fireEvent.click(guardar());

    await waitFor(() => expect(falsos.replace).toHaveBeenCalledWith("/inicio"));
    expect(falsos.elegirArea).toHaveBeenCalledWith(TRAUMA.id, undefined);
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("confirmar la misma área no pide código", async () => {
    falsos.elegirArea.mockResolvedValue({ usuario: usuario() });
    mostrar(usuario({ areaConfirmada: false }));
    fireEvent.click(screen.getByRole("button", { name: "Confirmar mi área" }));

    await waitFor(() => expect(falsos.elegirArea).toHaveBeenCalledWith(MANTENIMIENTO.id, undefined));
    expect(screen.queryByRole("dialog")).toBeNull();
  });
});

describe("Guardar mi área: el botón nunca queda cargando", () => {
  it("si el backend rechaza (límite de 24 h), sale de la carga, muestra cuándo y deja reintentar", async () => {
    falsos.elegirArea.mockRejectedValue(new ApiError(422, LIMITE_24H));
    mostrar(usuario({ areaConfirmada: false }));
    elegirTrauma();
    fireEvent.click(guardar());

    expect(await screen.findByText(LIMITE_24H)).toBeTruthy();
    expect(guardar().hasAttribute("aria-busy")).toBe(false);
    expect((guardar() as HTMLButtonElement).disabled).toBe(false);

    fireEvent.click(guardar());
    await waitFor(() => expect(falsos.elegirArea).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(guardar().hasAttribute("aria-busy")).toBe(false));
  });

  it("un 403 con motivo (el área la asigna Gestión) se muestra tal cual, sin dejar el botón cargando", async () => {
    const motivo = "Traumatología la asigna Gestión. Pedile el cambio a Dirección o a Calidad";
    falsos.elegirArea.mockRejectedValue(new ApiError(403, motivo));
    mostrar(usuario({ areaConfirmada: false }));
    elegirTrauma();
    fireEvent.click(guardar());

    expect(await screen.findByText(motivo)).toBeTruthy();
    expect(guardar().hasAttribute("aria-busy")).toBe(false);
  });

  it("después de un cambio exitoso el botón no queda cargando (Next conserva el estado al volver)", async () => {
    falsos.elegirArea.mockResolvedValue({ usuario: usuario() });
    mostrar(usuario({ areaConfirmada: false }));
    elegirTrauma();
    fireEvent.click(guardar());
    await waitFor(() => expect(falsos.replace).toHaveBeenCalled());
    await waitFor(() => expect(guardar().hasAttribute("aria-busy")).toBe(false));
  });
});
