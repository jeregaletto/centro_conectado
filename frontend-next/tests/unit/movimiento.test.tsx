// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { PanelAnimado } from "@/components/ui/Varios";
import { despuesDeAnimar } from "@/lib/movimiento";

describe("despuesDeAnimar", () => {
  it("sin Web Animations (jsdom, navegadores viejos) avisa enseguida, sin esperar", () => {
    const listo = vi.fn();
    despuesDeAnimar(document.createElement("dialog"), listo);
    expect(listo).toHaveBeenCalledTimes(1);
  });

  it("sin elemento avisa enseguida", () => {
    const listo = vi.fn();
    despuesDeAnimar(null, listo);
    expect(listo).toHaveBeenCalledTimes(1);
  });

  it("sin animaciones en curso (por ejemplo, con reduced-motion) avisa enseguida", () => {
    const el = document.createElement("div");
    Object.assign(el, { getAnimations: () => [] });
    const listo = vi.fn();
    despuesDeAnimar(el, listo);
    expect(listo).toHaveBeenCalledTimes(1);
  });

  it("con animaciones en curso espera a que terminen, aunque alguna se cancele", async () => {
    let terminar: () => void = () => {};
    const terminada = new Promise<void>((ok) => (terminar = ok));
    const el = document.createElement("div");
    Object.assign(el, { getAnimations: () => [{ finished: terminada }, { finished: Promise.reject(new Error("cancelada")) }] });
    const listo = vi.fn();
    despuesDeAnimar(el, listo);
    await Promise.resolve();
    expect(listo).not.toHaveBeenCalled();
    terminar();
    await vi.waitFor(() => expect(listo).toHaveBeenCalledTimes(1));
  });
});

describe("PanelAnimado", () => {
  afterEach(cleanup);

  it("pasa los atributos al panel (role, id, aria-label) y muestra el contenido con el fade de entrada", () => {
    render(
      <PanelAnimado clave="organigrama" id="panel" role="tabpanel" aria-label="Organigrama">
        <p>Organigrama del Centro</p>
      </PanelAnimado>,
    );
    const panel = screen.getByRole("tabpanel", { name: "Organigrama" });
    expect(panel.id).toBe("panel");
    expect(screen.getByText("Organigrama del Centro").parentElement?.className).toContain("entrada");
  });

  it("al cambiar de clave, el contenido nuevo se monta de nuevo (vuelve a entrar) y el alto queda automático", () => {
    const { rerender } = render(
      <PanelAnimado clave="organigrama" role="tabpanel">
        <p>Organigrama</p>
      </PanelAnimado>,
    );
    const antes = screen.getByText("Organigrama").parentElement;
    rerender(
      <PanelAnimado clave="directorio" role="tabpanel">
        <p>Directorio</p>
      </PanelAnimado>,
    );
    const despues = screen.getByText("Directorio").parentElement;
    expect(despues).not.toBe(antes);
    expect(despues?.className).toContain("entrada");
    // En jsdom no hay layout (todo mide 0): no hay nada que animar y el panel no queda con un alto fijo.
    expect(screen.getByRole("tabpanel").style.height).toBe("");
  });
});
