// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import { Esqueleto } from "@/components/ui/Esqueleto";

describe("Esqueleto", () => {
  afterEach(cleanup);

  it("es un role=status ocupado que anuncia «Cargando…» y no muestra ese texto a la vista", () => {
    render(<Esqueleto />);
    const estado = screen.getByRole("status");
    expect(estado.getAttribute("aria-busy")).toBe("true");
    expect(estado.getAttribute("aria-live")).toBe("polite");
    const texto = screen.getByText("Cargando…");
    expect(texto.className).toContain("sr-only");
  });

  it("anuncia el texto que se le pasa", () => {
    render(<Esqueleto texto="Consultando el asistente…" />);
    expect(screen.getByRole("status").textContent).toBe("Consultando el asistente…");
  });

  it("los bloques son decorativos (aria-hidden) y tienen el brillo de .esqueleto", () => {
    render(<Esqueleto cantidad={4} />);
    const estado = screen.getByTestId("esqueleto");
    const bloques = estado.querySelectorAll("[data-bloque]");
    expect(bloques).toHaveLength(4);
    expect(bloques[0].closest("[aria-hidden='true']")).not.toBeNull();
    expect(estado.querySelectorAll(".esqueleto").length).toBeGreaterThan(0);
  });

  it("en forma de renglones, un bloque por renglón; nunca menos de uno", () => {
    const { rerender } = render(<Esqueleto forma="renglones" cantidad={2} />);
    expect(screen.getByTestId("esqueleto").querySelectorAll("[data-bloque].esqueleto")).toHaveLength(2);
    rerender(<Esqueleto forma="renglones" cantidad={0} />);
    expect(screen.getByTestId("esqueleto").querySelectorAll("[data-bloque]")).toHaveLength(1);
  });
});
