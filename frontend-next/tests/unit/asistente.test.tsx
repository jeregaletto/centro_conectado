// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { TEXTOS } from "@/features/biblioteca/asistente/asistente";
import { PanelAsistente } from "@/features/biblioteca/asistente/PanelAsistente";
import { ApiError, MENSAJES, SIN_CONEXION, TIEMPO_AGOTADO } from "@/lib/api/errores";
import type { RespuestaAsistente } from "@/lib/tipos";

const falsos = vi.hoisted(() => ({ estadoAsistente: vi.fn(), preguntar: vi.fn() }));

vi.mock("@/lib/api", () => ({
  api: { biblioteca: { estadoAsistente: falsos.estadoAsistente, preguntar: falsos.preguntar } },
}));

const PII = "Sacá los datos del paciente de la pregunta (nombre, DNI, CUIL o número de historia clínica).";

const CON_FUENTES: RespuestaAsistente = {
  encontrado: true,
  respuesta: "El pase de guardia se hace a las 6, a las 14 y a las 22 horas.",
  fuentes: [
    {
      documentoId: 8,
      titulo: "Protocolo de pase de guardia",
      version: "2.0",
      fragmento: 1,
      extracto: "El pase de guardia se hace en cada cambio de turno: a las 6, a las 14 y a las 22 horas.",
      tienePdf: true,
    },
    {
      documentoId: 30,
      titulo: "Organigrama (enlace externo)",
      version: null,
      fragmento: 2,
      extracto: "Texto del organigrama.",
      tienePdf: false,
    },
  ],
};

/** Una promesa que el test resuelve cuando quiere (para ver el estado "esperando"). */
function pendiente<T>() {
  let resolver!: (v: T) => void;
  const promesa = new Promise<T>((r) => (resolver = r));
  return { promesa, resolver };
}

async function habilitado() {
  falsos.estadoAsistente.mockResolvedValue({ habilitado: true });
  render(<PanelAsistente />);
  return screen.findByRole("textbox", { name: /qué querés saber/i });
}

async function preguntar(texto: string) {
  const campo = await habilitado();
  fireEvent.change(campo, { target: { value: texto } });
  fireEvent.click(screen.getByRole("button", { name: "Preguntar" }));
  return campo;
}

beforeEach(() => {
  falsos.estadoAsistente.mockReset();
  falsos.preguntar.mockReset();
});

afterEach(cleanup);

describe("PanelAsistente: estado al cargar", () => {
  it("consulta /estado y, mientras tanto, no muestra el campo", async () => {
    const estado = pendiente<{ habilitado: boolean }>();
    falsos.estadoAsistente.mockReturnValue(estado.promesa);
    render(<PanelAsistente />);

    expect(screen.getByText("Consultando el asistente…")).toBeTruthy();
    expect(screen.queryByRole("textbox")).toBeNull();

    estado.resolver({ habilitado: true });
    expect(await screen.findByRole("textbox", { name: /qué querés saber/i })).toBeTruthy();
    expect(falsos.estadoAsistente).toHaveBeenCalledOnce();
  });

  it("si está deshabilitado lo dice en vez de mostrar el campo", async () => {
    falsos.estadoAsistente.mockResolvedValue({ habilitado: false });
    render(<PanelAsistente />);

    expect(await screen.findByText(TEXTOS.deshabilitado)).toBeTruthy();
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.queryByRole("button", { name: "Preguntar" })).toBeNull();
  });

  it("si no se puede consultar el estado, avisa sin romper la pantalla", async () => {
    falsos.estadoAsistente.mockRejectedValue(new ApiError(SIN_CONEXION, MENSAJES.sinConexion));
    render(<PanelAsistente />);

    expect(await screen.findByText(TEXTOS.sinEstado)).toBeTruthy();
    expect(screen.queryByRole("textbox")).toBeNull();
  });
});

describe("PanelAsistente: la pregunta", () => {
  it("muestra el límite de 500 caracteres y no deja escribir más", async () => {
    const campo = (await habilitado()) as HTMLTextAreaElement;

    expect(screen.getByTestId("contador-pregunta").textContent).toBe("0 / 500 caracteres");
    fireEvent.change(campo, { target: { value: "¿Hola?" } });
    expect(screen.getByTestId("contador-pregunta").textContent).toBe("6 / 500 caracteres");
    expect(campo.maxLength).toBe(500);
  });

  it("vacía no sale del navegador", async () => {
    await preguntar("    ");

    expect(await screen.findByText("Escribí una pregunta")).toBeTruthy();
    expect(falsos.preguntar).not.toHaveBeenCalled();
  });

  it("mientras espera: botón deshabilitado, aviso de carga y sin doble envío", async () => {
    const respuesta = pendiente<RespuestaAsistente>();
    falsos.preguntar.mockReturnValue(respuesta.promesa);

    await preguntar("  ¿A qué hora es el pase de guardia?  ");

    const boton = screen.getByRole("button", { name: /Preguntar/ }) as HTMLButtonElement;
    expect(boton.disabled).toBe(true);
    expect(boton.getAttribute("aria-busy")).toBe("true");
    expect(screen.getByText("Buscando en los documentos…")).toBeTruthy();
    fireEvent.submit(boton.closest("form")!);
    expect(falsos.preguntar).toHaveBeenCalledOnce();
    expect(falsos.preguntar).toHaveBeenCalledWith("¿A qué hora es el pase de guardia?");

    respuesta.resolver(CON_FUENTES);
    expect(await screen.findByText(CON_FUENTES.respuesta)).toBeTruthy();
    expect((screen.getByRole("button", { name: "Preguntar" }) as HTMLButtonElement).disabled).toBe(false);
    expect(screen.queryByText("Buscando en los documentos…")).toBeNull();
  });
});

describe("PanelAsistente: la respuesta", () => {
  it("muestra las fuentes que devolvió el servidor, con el extracto plegado y el PDF por el endpoint con permisos", async () => {
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    await preguntar("¿A qué hora es el pase de guardia?");

    await screen.findByText(CON_FUENTES.respuesta);
    const items = screen.getAllByRole("listitem");
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain("Protocolo de pase de guardia");
    expect(items[0].textContent).toContain("Versión 2.0 · Fragmento 1");

    const plegado = items[0].querySelector("details")!;
    expect(plegado.open).toBe(false);
    expect(plegado.querySelector("summary")!.textContent).toBe("Ver el texto citado");
    expect(plegado.textContent).toContain(CON_FUENTES.fuentes[0].extracto);

    const pdf = screen.getByRole("link", { name: "Abrir PDF: Protocolo de pase de guardia" });
    expect(pdf.getAttribute("href")).toBe("/api/proxy/biblioteca/documentos/8/pdf");
    expect(pdf.getAttribute("target")).toBe("_blank");
    expect(pdf.getAttribute("rel")).toBe("noopener noreferrer");
    // Una fuente con enlace externo no tiene botón de PDF.
    expect(items[1].querySelector("a")).toBeNull();
    expect(screen.getByText(TEXTOS.aviso)).toBeTruthy();
  });

  it("todo lo del servidor se muestra como texto, nunca como HTML", async () => {
    const malicioso = '<img src=x onerror="alert(1)">';
    falsos.preguntar.mockResolvedValue({
      encontrado: true,
      respuesta: malicioso,
      fuentes: [{ ...CON_FUENTES.fuentes[0], titulo: malicioso, extracto: malicioso }],
    });
    await preguntar("¿Algo?");

    expect(await screen.findAllByText(malicioso)).toHaveLength(3);
    expect(document.querySelector("img")).toBeNull();
    expect(document.body.innerHTML).not.toContain("<img");
  });

  it("si no encontró nada lo dice, sin fuentes", async () => {
    falsos.preguntar.mockResolvedValue({
      encontrado: false,
      respuesta: "No encontré eso en los documentos del centro.",
      fuentes: [],
    });
    await preguntar("¿Quién ganó el mundial?");

    expect(await screen.findByText("No encontré eso en los documentos del centro.")).toBeTruthy();
    expect(screen.getByText(TEXTOS.sinRespuesta)).toBeTruthy();
    expect(screen.queryByText("Fuentes")).toBeNull();
  });
});

describe("PanelAsistente: errores claros, sin detalles técnicos", () => {
  it("400 por datos de pacientes: el mensaje del servidor queda debajo del campo", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(400, "Revisá los datos ingresados", { pregunta: PII }));
    const campo = await preguntar("¿Cómo sigo con el paciente Pérez, DNI 30.123.456?");

    expect(await screen.findByText(PII)).toBeTruthy();
    expect(campo.getAttribute("aria-invalid")).toBe("true");
    expect(campo.getAttribute("aria-describedby")).toContain("campo-pregunta-error");
  });

  it("429: le pide que espere", async () => {
    falsos.preguntar.mockRejectedValue(
      new ApiError(429, "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo."),
    );
    await preguntar("¿Sexta pregunta?");

    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(screen.getByText("Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo.")).toBeTruthy();
  });

  it("503: el asistente no pudo responder ahora", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(503, "Service Unavailable"));
    await preguntar("¿Algo?");

    expect(await screen.findByText(TEXTOS.noDisponible)).toBeTruthy();
    expect(screen.queryByText("Service Unavailable")).toBeNull();
  });

  it("timeout: tardó demasiado", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(TIEMPO_AGOTADO, MENSAJES.tiempoAgotado));
    await preguntar("¿Algo?");

    expect(await screen.findByText(TEXTOS.tiempoAgotado)).toBeTruthy();
  });

  it("un error inesperado nunca muestra el detalle técnico", async () => {
    falsos.preguntar.mockRejectedValue(new TypeError("Cannot read properties of undefined (reading 'fuentes')"));
    await preguntar("¿Algo?");

    expect(await screen.findByText(MENSAJES.generico)).toBeTruthy();
    expect(screen.queryByText(/Cannot read properties/)).toBeNull();
  });
});
