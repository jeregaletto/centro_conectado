// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { DatosDemo } from "@/features/login/credencialesDemo";
import { USUARIOS_DEMO } from "@/features/login/demo";
import { PantallaLogin } from "@/features/login/PantallaLogin";
import { SelectorDemo } from "@/features/login/SelectorDemo";

// credencialesDemo es solo de servidor: en el test se importa igual para probar el flag.
vi.mock("server-only", () => ({}));

const falsos = vi.hoisted(() => ({ iniciarSesion: vi.fn(), cerrarSesion: vi.fn() }));
vi.mock("@/features/login/sesion", () => ({
  iniciarSesion: falsos.iniciarSesion,
  cerrarSesion: falsos.cerrarSesion,
}));

const DEMO: DatosDemo = { usuarios: USUARIOS_DEMO, password: "clave-de-prueba" };

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
});

describe("SelectorDemo", () => {
  it("muestra nombre, rol, puesto y área de cada usuario de prueba, y que es modo demo", () => {
    render(<SelectorDemo usuarios={USUARIOS_DEMO} alElegir={() => {}} />);

    expect(screen.getByText("Modo demo")).toBeTruthy();
    const botones = screen.getAllByRole("button");
    expect(botones).toHaveLength(USUARIOS_DEMO.length);
    const kinesio = screen.getByRole("button", { name: /Ana Torres/ });
    expect(kinesio.textContent).toContain("Profesional · Kinesióloga");
    expect(kinesio.textContent).toContain("Traumatología");
  });

  it("al elegir una tarjeta avisa qué usuario se eligió", () => {
    const alElegir = vi.fn();
    render(<SelectorDemo usuarios={USUARIOS_DEMO} alElegir={alElegir} />);

    fireEvent.click(screen.getByRole("button", { name: /Diego Sosa/ }));

    expect(alElegir).toHaveBeenCalledWith("terapista");
  });

  it("no se puede elegir mientras se está ingresando", () => {
    render(<SelectorDemo usuarios={USUARIOS_DEMO} alElegir={() => {}} ocupado />);
    expect(screen.getAllByRole("button").every((b) => (b as HTMLButtonElement).disabled)).toBe(true);
  });
});

describe("PantallaLogin con el selector", () => {
  beforeEach(() => {
    falsos.iniciarSesion.mockReset();
    // Nunca resuelve: el test mira qué se mandó, no la navegación.
    falsos.iniciarSesion.mockReturnValue(new Promise(() => {}));
  });

  it("sin modo demo no hay selector", () => {
    render(<PantallaLogin volver="/inicio" vencida={false} cambiar={false} demo={null} />);
    expect(screen.queryByText("Modo demo")).toBeNull();
    expect(screen.queryByRole("button", { name: /Diego Sosa/ })).toBeNull();
  });

  it("un clic completa usuario y contraseña de demo y envía el formulario", async () => {
    render(<PantallaLogin volver="/inicio" vencida={false} cambiar={false} demo={DEMO} />);

    fireEvent.click(screen.getByRole("button", { name: /Diego Sosa/ }));

    expect((screen.getByLabelText("DNI o usuario") as HTMLInputElement).value).toBe("terapista");
    expect((screen.getByLabelText("Contraseña", { exact: true }) as HTMLInputElement).value).toBe("clave-de-prueba");
    await waitFor(() =>
      expect(falsos.iniciarSesion).toHaveBeenCalledWith({ usuario: "terapista", password: "clave-de-prueba", recordar: false }),
    );
  });
});

describe("datosDemo (flag MODO_DEMO)", () => {
  it("solo con MODO_DEMO=true manda usuarios y contraseña", async () => {
    const { datosDemo } = await import("@/features/login/credencialesDemo");

    vi.stubEnv("MODO_DEMO", "true");
    const prendido = datosDemo();
    expect(prendido?.usuarios).toBe(USUARIOS_DEMO);
    expect(prendido?.password).toBeTruthy();

    for (const valor of ["false", "1", "TRUE", ""]) {
      vi.stubEnv("MODO_DEMO", valor);
      expect(datosDemo()).toBeNull();
    }
    vi.stubEnv("MODO_DEMO", undefined);
    expect(datosDemo()).toBeNull();
  });
});
