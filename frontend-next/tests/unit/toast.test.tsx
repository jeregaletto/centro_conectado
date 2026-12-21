// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { DURACION_TOAST_MS, ProveedorAvisos, SALIDA_TOAST_MS, useAvisos } from "@/components/ui/Toast";

function Botones() {
  const avisar = useAvisos();
  return (
    <>
      <button type="button" onClick={() => avisar("Aviso publicado")}>
        ok
      </button>
      <button type="button" onClick={() => avisar("No se pudo guardar", "error")}>
        error
      </button>
    </>
  );
}

function pantalla() {
  render(
    <ProveedorAvisos>
      <Botones />
    </ProveedorAvisos>,
  );
}

describe("Toast (ProveedorAvisos)", () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  it("la región aria-live existe siempre, aunque no haya toast, para que el lector la escuche al cambiar", () => {
    pantalla();
    const region = screen.getByRole("status");
    expect(region.getAttribute("aria-live")).toBe("polite");
    expect(screen.queryByTestId("toast")).toBeNull();
  });

  it("muestra la confirmación dentro de la región aria-live", () => {
    pantalla();
    fireEvent.click(screen.getByRole("button", { name: "ok" }));
    const toast = screen.getByTestId("toast");
    expect(toast.textContent).toBe("Aviso publicado");
    expect(toast.getAttribute("data-tono")).toBe("ok");
    expect(screen.getByRole("status").contains(toast)).toBe(true);
    // Entra con la animación de .toast (app/globals.css).
    expect(toast.className).toContain("toast");
  });

  it("los errores van con su tono", () => {
    pantalla();
    fireEvent.click(screen.getByRole("button", { name: "error" }));
    expect(screen.getByTestId("toast").getAttribute("data-tono")).toBe("error");
    expect(screen.getByTestId("toast").className).toContain("bg-error");
  });

  it("a los 4 s empieza la salida y al terminarla desaparece", () => {
    pantalla();
    fireEvent.click(screen.getByRole("button", { name: "ok" }));
    act(() => vi.advanceTimersByTime(DURACION_TOAST_MS - 1));
    expect(screen.getByTestId("toast").hasAttribute("data-saliendo")).toBe(false);
    act(() => vi.advanceTimersByTime(1));
    expect(screen.getByTestId("toast").hasAttribute("data-saliendo")).toBe(true);
    act(() => vi.advanceTimersByTime(SALIDA_TOAST_MS));
    expect(screen.queryByTestId("toast")).toBeNull();
  });

  it("un aviso nuevo reemplaza al anterior y reinicia el tiempo", () => {
    pantalla();
    fireEvent.click(screen.getByRole("button", { name: "ok" }));
    act(() => vi.advanceTimersByTime(DURACION_TOAST_MS - 100));
    fireEvent.click(screen.getByRole("button", { name: "error" }));
    expect(screen.getAllByTestId("toast")).toHaveLength(1);
    expect(screen.getByTestId("toast").textContent).toBe("No se pudo guardar");
    act(() => vi.advanceTimersByTime(200));
    expect(screen.getByTestId("toast").hasAttribute("data-saliendo")).toBe(false);
  });
});
