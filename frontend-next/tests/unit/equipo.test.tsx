// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { PantallaEquipo } from "@/features/equipo/PantallaEquipo";
import { ALT_ORGANIGRAMA, areasCon } from "@/features/equipo/estructura";
import type { PestanaEquipo } from "@/features/equipo/pestanas";
import type { AQuienAcudir, Contacto } from "@/lib/tipos";

import { conSesion, contacto, persona } from "./soporte";

const falsos = vi.hoisted(() => ({ buscar: vi.fn(), contador: vi.fn(() => Promise.resolve({ noLeidas: 0 })) }));
vi.mock("@/lib/api", () => ({
  api: { directorio: { buscar: falsos.buscar }, notificaciones: { contador: falsos.contador } },
}));

afterEach(() => cleanup());

const MARTA = contacto(2, "Marta Gómez", { telefono: "11 5555-0201", interno: "201" });
const PERSONAS: Contacto[] = [MARTA, contacto(3, "Diego Sosa", { interno: "202" })];

const sector = (id: number, codigo: string, nombre: string) => ({ id, codigo, nombre });
const fila = (id: number, tema: string, extra: Partial<AQuienAcudir> = {}): AQuienAcudir => ({
  id,
  tema,
  descripcion: null,
  sector: null,
  contacto: null,
  destino: null,
  enlace: null,
  areaPropia: false,
  ...extra,
});
const ACUDIR: AQuienAcudir[] = [
  fila(1, "Cambio de horario o de turno", { sector: sector(19, "ADMINISTRACION", "Administración y recepción") }),
  fila(2, "Duda sobre un protocolo", { sector: sector(16, "CALIDAD", "Gestión de calidad y comunicación") }),
  fila(3, "Capacitación o docencia", { sector: sector(17, "DICAD", "DICAD") }),
  fila(4, "Una sala o un equipo que no funciona", { sector: sector(21, "MANTENIMIENTO", "Mantenimiento y maestranza") }),
  fila(5, "Una inquietud sobre el trabajo", {
    areaPropia: true,
    destino: "Tu jefe o referente de área",
    sector: sector(1, "NEURO_ADULTOS", "Neurorehabilitación · Adultos"),
    contacto: MARTA,
  }),
  fila(6, "Una queja o sugerencia", { destino: "Buzón", enlace: "/buzon" }),
];

function abrir(pestanaInicial: PestanaEquipo = "organigrama") {
  return render(
    conSesion(
      persona("PROFESIONAL"),
      <PantallaEquipo
        pestanaInicial={pestanaInicial}
        personasIniciales={PERSONAS}
        sectores={[]}
        aQuienAcudir={ACUDIR}
        errorPersonas={null}
        errorSecundario={null}
      />,
    ),
  );
}

describe("Equipo", () => {
  it("tiene tres pestañas: Organigrama, Directorio y A quién acudir", () => {
    abrir();
    expect(screen.getAllByRole("tab").map((t) => t.textContent)).toEqual(["Organigrama", "Directorio", "A quién acudir"]);
    expect(screen.getByRole("tab", { name: "Organigrama" }).getAttribute("aria-selected")).toBe("true");
  });

  it("el organigrama tiene alt descriptivo y la estructura en texto, con las áreas a confirmar", () => {
    abrir();
    const imagen = screen.getByRole("img", { name: ALT_ORGANIGRAMA });
    expect(imagen.getAttribute("src")).toBe("/organigrama.svg");
    expect(ALT_ORGANIGRAMA).toContain("a confirmar");
    expect(areasCon("A_CONFIRMAR")).toEqual([
      "Gestión de calidad",
      "Capacitación y docencia",
      "Investigación y protocolos",
      "Técnico",
      "Mantenimiento",
    ]);
    const estructura = screen.getByTestId("estructura-organigrama");
    expect(estructura.textContent).toContain("Gestión de calidad");
    expect(estructura.textContent).toContain("(Ubicación a confirmar)");
    expect(estructura.textContent).toContain("Dirección General");
  });

  it("no nombra a personas ni organizaciones reales", () => {
    abrir();
    const texto = (document.body.textContent ?? "") + ALT_ORGANIGRAMA;
    expect(texto).not.toMatch(/jer[aá]rquicos/i);
  });

  it("el organigrama se acerca, se aleja y vuelve a verse completo, con botones y con el teclado", () => {
    abrir();
    const imagen = screen.getByTestId("imagen-organigrama");
    const zoom = () => screen.getByTestId("zoom-organigrama").textContent;
    expect(zoom()).toBe("Zoom 100 %");
    expect(screen.getByRole("button", { name: /Alejar/ }).hasAttribute("disabled")).toBe(true);

    fireEvent.click(screen.getByRole("button", { name: /Acercar/ }));
    expect(zoom()).toBe("Zoom 125 %");
    expect(imagen.style.transform).toContain("scale(1.25)");

    fireEvent.keyDown(screen.getByRole("group", { name: /Organigrama/ }), { key: "+" });
    expect(zoom()).toBe("Zoom 156 %");

    fireEvent.click(screen.getByRole("button", { name: "Ver completo" }));
    expect(zoom()).toBe("Zoom 100 %");
    expect(imagen.style.transform).toContain("scale(1)");
  });

  it("el directorio muestra a las personas con botón de llamar (tel:) y sus rótulos", () => {
    abrir("directorio");
    const marta = screen.getByText("Marta Gómez").closest("li");
    expect(marta).not.toBeNull();
    const llamar = within(marta as HTMLElement).getByRole("link", { name: /Llamar/ });
    expect(llamar.getAttribute("href")).toBe("tel:1155550201");
    expect(marta?.textContent).toContain("Interno 201");
    // Sin teléfono, no hay botón de llamar.
    const diego = screen.getByText("Diego Sosa").closest("li") as HTMLElement;
    expect(within(diego).queryByRole("link", { name: /Llamar/ })).toBeNull();
  });

  it("A quién acudir es una tabla de 6 filas, con la queja enlazada al Buzón", () => {
    abrir("acudir");
    const tabla = screen.getByRole("table", { name: "A quién acudir" });
    const filas = within(tabla).getAllByRole("rowheader");
    expect(filas.map((f) => f.textContent)).toEqual(ACUDIR.map((a) => a.tema));
    expect(within(tabla).getAllByRole("columnheader").map((c) => c.textContent)).toEqual([
      "Si necesitás…",
      "Acudí a",
      "Contacto",
    ]);
    expect(within(tabla).getByRole("link", { name: "Buzón" }).getAttribute("href")).toBe("/buzon");
  });

  it("la inquietud va al jefe o referente del área propia, con su contacto", () => {
    abrir("acudir");
    const inquietud = screen.getByRole("rowheader", { name: "Una inquietud sobre el trabajo" }).closest("tr") as HTMLElement;
    expect(inquietud.textContent).toContain("Tu jefe o referente de área");
    expect(inquietud.textContent).toContain("Neurorehabilitación · Adultos");
    expect(within(inquietud).getByRole("link", { name: /Llamar/ }).getAttribute("href")).toBe("tel:1155550201");
  });
});
