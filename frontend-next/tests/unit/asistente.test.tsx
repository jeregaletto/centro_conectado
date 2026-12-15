// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { SUGERENCIAS, TEXTOS } from "@/features/biblioteca/asistente/asistente";
import { TOPE_MENSAJES } from "@/features/biblioteca/asistente/conversacion";
import { PanelAsistente } from "@/features/biblioteca/asistente/PanelAsistente";
import { ApiError, MENSAJES, SIN_CONEXION, TIEMPO_AGOTADO } from "@/lib/api/errores";
import type { RespuestaAsistente } from "@/lib/tipos";

const falsos = vi.hoisted(() => ({ estadoAsistente: vi.fn(), preguntar: vi.fn() }));

vi.mock("@/lib/api", () => ({
  api: { biblioteca: { estadoAsistente: falsos.estadoAsistente, preguntar: falsos.preguntar } },
}));

const PII = "Sacá los datos del paciente de la pregunta (nombre, DNI, CUIL o número de historia clínica).";
const LIMITE = "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo.";

const CON_FUENTES: RespuestaAsistente = {
  encontrado: true,
  respuesta: "El pase de guardia se hace a las 6, a las 14 y a las 22 horas, y dura como máximo 15 minutos.",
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

const NO_ENCONTRADO: RespuestaAsistente = {
  encontrado: false,
  respuesta: "No encontré eso en los documentos del centro.",
  fuentes: [],
};

/** Una promesa que el test resuelve cuando quiere (para ver el estado "esperando"). */
function pendiente<T>() {
  let resolver!: (v: T) => void;
  let rechazar!: (e: unknown) => void;
  const promesa = new Promise<T>((r, x) => {
    resolver = r;
    rechazar = x;
  });
  return { promesa, resolver, rechazar };
}

/** prefers-reduced-motion: con `true`, la respuesta se muestra de una (sin revelado por palabras). */
function movimientoReducido(reducido: boolean) {
  Object.defineProperty(window, "matchMedia", {
    configurable: true,
    writable: true,
    value: (query: string) => ({
      matches: reducido && query.includes("reduce"),
      media: query,
      onchange: null,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
      dispatchEvent: () => false,
    }),
  });
}

const campo = () => screen.getByRole("textbox", { name: /qué querés saber/i }) as HTMLTextAreaElement;
const botonEnviar = () => screen.getByRole("button", { name: /^Enviar/ }) as HTMLButtonElement;
const conversacionLog = () => screen.getByRole("log", { name: "Conversación con el asistente" });

async function habilitado() {
  falsos.estadoAsistente.mockResolvedValue({ habilitado: true });
  render(<PanelAsistente />);
  return screen.findByRole("textbox", { name: /qué querés saber/i });
}

async function preguntar(texto: string) {
  const c = await habilitado();
  escribirYEnviar(texto);
  return c;
}

function escribirYEnviar(texto: string) {
  fireEvent.change(campo(), { target: { value: texto } });
  fireEvent.click(botonEnviar());
}

/** Espera a que termine la consulta en vuelo (el botón Enviar vuelve a estar habilitado). */
async function esperarFinDeConsulta() {
  await waitFor(() => expect(botonEnviar().disabled).toBe(false));
}

beforeEach(() => {
  falsos.estadoAsistente.mockReset();
  falsos.preguntar.mockReset();
  movimientoReducido(true);
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("PanelAsistente: estado al cargar", () => {
  it("consulta /estado y, mientras tanto, no muestra el chat", async () => {
    const estado = pendiente<{ habilitado: boolean }>();
    falsos.estadoAsistente.mockReturnValue(estado.promesa);
    render(<PanelAsistente />);

    expect(screen.getByText("Consultando el asistente…")).toBeTruthy();
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.queryByRole("log")).toBeNull();

    estado.resolver({ habilitado: true });
    expect(await screen.findByRole("textbox", { name: /qué querés saber/i })).toBeTruthy();
    expect(falsos.estadoAsistente).toHaveBeenCalledOnce();
  });

  it("si está deshabilitado lo dice en vez de mostrar el chat", async () => {
    falsos.estadoAsistente.mockResolvedValue({ habilitado: false });
    render(<PanelAsistente />);

    expect(await screen.findByText(TEXTOS.deshabilitado)).toBeTruthy();
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.queryByRole("log")).toBeNull();
    expect(screen.queryByRole("button", { name: /Enviar/ })).toBeNull();
  });

  it("si no se puede consultar el estado, avisa sin romper la pantalla", async () => {
    falsos.estadoAsistente.mockRejectedValue(new ApiError(SIN_CONEXION, MENSAJES.sinConexion));
    render(<PanelAsistente />);

    expect(await screen.findByText(TEXTOS.sinEstado)).toBeTruthy();
    expect(screen.queryByRole("textbox")).toBeNull();
  });

  it("habilitado: encabezado del chat, bienvenida, aviso de datos de pacientes y sugerencias", async () => {
    await habilitado();

    expect(screen.getByRole("heading", { name: TEXTOS.titulo })).toBeTruthy();
    expect(screen.getByText(TEXTOS.porSeparado)).toBeTruthy();
    expect(within(conversacionLog()).getByText(TEXTOS.bienvenida)).toBeTruthy();
    // El aviso está junto al campo (es su ayuda), no solo en la bienvenida.
    const ayuda = document.getElementById(campo().getAttribute("aria-describedby")!.split(" ")[0])!;
    expect(ayuda.textContent).toContain("No escribas nombres, DNI ni datos de pacientes.");
    const sugerencias = screen.getByRole("group", { name: "Preguntas sugeridas" });
    expect(within(sugerencias).getAllByRole("button").map((b) => b.textContent)).toEqual([...SUGERENCIAS]);
    expect((screen.getByRole("button", { name: "Nueva conversación" }) as HTMLButtonElement).disabled).toBe(true);
  });
});

describe("PanelAsistente: la pregunta", () => {
  it("muestra el límite de 500 caracteres y no deja escribir más", async () => {
    const c = (await habilitado()) as HTMLTextAreaElement;

    expect(screen.getByTestId("contador-pregunta").textContent).toBe("0 / 500 caracteres");
    fireEvent.change(c, { target: { value: "¿Hola?" } });
    expect(screen.getByTestId("contador-pregunta").textContent).toBe("6 / 500 caracteres");
    expect(c.maxLength).toBe(500);
  });

  it("vacía no sale del navegador ni entra al historial", async () => {
    await preguntar("    ");

    expect(await screen.findByText("Escribí una pregunta")).toBeTruthy();
    expect(falsos.preguntar).not.toHaveBeenCalled();
    expect(within(conversacionLog()).queryByText("Vos")).toBeNull();
  });

  it("la burbuja de la pregunta aparece antes de la respuesta, el campo se limpia y el asistente muestra que está buscando", async () => {
    const respuesta = pendiente<RespuestaAsistente>();
    falsos.preguntar.mockReturnValue(respuesta.promesa);

    await preguntar("  ¿A qué hora es el pase de guardia?  ");

    const log = conversacionLog();
    expect(within(log).getByText("Vos")).toBeTruthy();
    expect(within(log).getByText("¿A qué hora es el pase de guardia?")).toBeTruthy();
    expect(within(log).getByText(TEXTOS.buscando)).toBeTruthy();
    expect(campo().value).toBe("");
    expect(falsos.preguntar).toHaveBeenCalledWith("¿A qué hora es el pase de guardia?");
    // Con mensajes, las sugerencias se ocultan.
    expect(screen.queryByRole("group", { name: "Preguntas sugeridas" })).toBeNull();

    respuesta.resolver(CON_FUENTES);
    expect(await within(log).findByText(CON_FUENTES.respuesta)).toBeTruthy();
    expect(within(log).queryByText(TEXTOS.buscando)).toBeNull();
  });

  it("mientras espera: Enviar deshabilitado y ocupado, sin doble envío por clic, submit ni Enter", async () => {
    const respuesta = pendiente<RespuestaAsistente>();
    falsos.preguntar.mockReturnValue(respuesta.promesa);
    await preguntar("¿A qué hora es el pase de guardia?");

    expect(botonEnviar().disabled).toBe(true);
    expect(botonEnviar().getAttribute("aria-busy")).toBe("true");
    expect((screen.getByRole("button", { name: "Nueva conversación" }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(campo(), { target: { value: "¿Otra?" } });
    fireEvent.submit(campo().closest("form")!);
    fireEvent.keyDown(campo(), { key: "Enter" });
    fireEvent.click(botonEnviar());
    expect(falsos.preguntar).toHaveBeenCalledOnce();

    respuesta.resolver(CON_FUENTES);
    await esperarFinDeConsulta();
    expect(botonEnviar().getAttribute("aria-busy")).toBeNull();
  });

  it("la etapa del indicador cambia por tiempo: 'Buscando' y, pasados ~2 s, 'Redactando'", async () => {
    vi.useFakeTimers();
    const respuesta = pendiente<RespuestaAsistente>();
    falsos.preguntar.mockReturnValue(respuesta.promesa);
    falsos.estadoAsistente.mockResolvedValue({ habilitado: true });
    render(<PanelAsistente />);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    escribirYEnviar("¿Algo?");

    expect(screen.getByText(TEXTOS.buscando)).toBeTruthy();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_999);
    });
    expect(screen.getByText(TEXTOS.buscando)).toBeTruthy();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(screen.getByText(TEXTOS.redactando)).toBeTruthy();
    expect(screen.queryByText(TEXTOS.buscando)).toBeNull();
  });

  it("Enter envía; Shift+Enter y el Enter de un IME no", async () => {
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    await habilitado();
    fireEvent.change(campo(), { target: { value: "¿A qué hora es el pase de guardia?" } });

    fireEvent.keyDown(campo(), { key: "Enter", shiftKey: true });
    fireEvent.keyDown(campo(), { key: "Enter", isComposing: true });
    fireEvent.keyDown(campo(), { key: "Enter", keyCode: 229 });
    expect(falsos.preguntar).not.toHaveBeenCalled();

    fireEvent.keyDown(campo(), { key: "Enter" });
    expect(falsos.preguntar).toHaveBeenCalledWith("¿A qué hora es el pase de guardia?");
    await esperarFinDeConsulta();
  });

  it("una sugerencia se envía como pregunta y el foco vuelve al campo con la respuesta", async () => {
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    await habilitado();

    fireEvent.click(screen.getByRole("button", { name: SUGERENCIAS[0] }));

    expect(falsos.preguntar).toHaveBeenCalledWith(SUGERENCIAS[0]);
    expect(within(conversacionLog()).getByText(SUGERENCIAS[0])).toBeTruthy();
    await within(conversacionLog()).findByText(CON_FUENTES.respuesta);
    await esperarFinDeConsulta();
    expect(document.activeElement).toBe(campo());
  });
});

describe("PanelAsistente: la respuesta", () => {
  it("muestra las fuentes que devolvió el servidor, con el extracto plegado y el PDF por el endpoint con permisos", async () => {
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    await preguntar("¿A qué hora es el pase de guardia?");

    await screen.findByText(CON_FUENTES.respuesta);
    const fuentes = screen.getByRole("list", { name: "Fuentes" });
    const items = within(fuentes).getAllByRole("listitem");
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

  it("todo lo del servidor (y la pregunta) se muestra como texto, nunca como HTML", async () => {
    const malicioso = '<img src=x onerror="alert(1)">';
    falsos.preguntar.mockResolvedValue({
      encontrado: true,
      respuesta: malicioso,
      fuentes: [{ ...CON_FUENTES.fuentes[0], titulo: malicioso, extracto: malicioso }],
    });
    await preguntar(malicioso);

    await screen.findByText(TEXTOS.aviso);
    // La pregunta, la respuesta, el título y el extracto: cuatro veces como texto literal.
    expect(screen.getAllByText(malicioso)).toHaveLength(4);
    expect(document.querySelector("img")).toBeNull();
    expect(document.body.innerHTML).not.toContain("<img");
  });

  it("si no encontró nada lo dice en una burbuja normal, sin fuentes ni aviso de IA", async () => {
    falsos.preguntar.mockResolvedValue(NO_ENCONTRADO);
    await preguntar("¿Quién ganó el mundial?");

    expect(await screen.findByText(NO_ENCONTRADO.respuesta)).toBeTruthy();
    expect(screen.getByText(TEXTOS.sinRespuesta)).toBeTruthy();
    expect(screen.queryByRole("list", { name: "Fuentes" })).toBeNull();
    expect(screen.queryByText(TEXTOS.aviso)).toBeNull();
    expect(screen.queryByRole("button", { name: "Reintentar" })).toBeNull();
  });

  it("parcial: avisa debajo de la respuesta y antes de las fuentes", async () => {
    falsos.preguntar.mockResolvedValue({ ...CON_FUENTES, parcial: true });
    await preguntar("¿A qué hora es el pase de guardia?");

    const aviso = await screen.findByText("Respuesta con información parcial por límite de consultas.");
    const respuesta = screen.getByText(CON_FUENTES.respuesta);
    const fuentes = screen.getByRole("list", { name: "Fuentes" });
    expect(respuesta.compareDocumentPosition(aviso) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(aviso.compareDocumentPosition(fuentes) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("parcial sin resultado: también avisa, porque la información que falta podría existir", async () => {
    falsos.preguntar.mockResolvedValue({ ...NO_ENCONTRADO, parcial: true });
    await preguntar("¿Quién ganó el mundial?");

    expect(await screen.findByText(TEXTOS.parcial)).toBeTruthy();
    expect(screen.getByText(TEXTOS.sinRespuesta)).toBeTruthy();
  });

  it("sin parcial (el backend no lo manda) o con parcial: false, no hay aviso", async () => {
    falsos.preguntar.mockResolvedValueOnce(CON_FUENTES).mockResolvedValueOnce({ ...NO_ENCONTRADO, parcial: false });
    await preguntar("¿A qué hora es el pase de guardia?");
    await screen.findByText(CON_FUENTES.respuesta);
    await esperarFinDeConsulta();
    escribirYEnviar("¿Quién ganó el mundial?");
    await screen.findByText(NO_ENCONTRADO.respuesta);

    expect(screen.queryByText(TEXTOS.parcial)).toBeNull();
  });

  it("revela el texto de a palabras; las fuentes y el aviso aparecen al terminar, y recién ahí se anuncia", async () => {
    vi.useFakeTimers();
    movimientoReducido(false);
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    falsos.estadoAsistente.mockResolvedValue({ habilitado: true });
    render(<PanelAsistente />);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    escribirYEnviar("¿A qué hora es el pase de guardia?");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    const fila = conversacionLog().lastElementChild as HTMLElement;
    // Fuera del árbol accesible mientras se revela: el lector de pantalla no la lee palabra por palabra.
    expect(fila.getAttribute("aria-hidden")).toBe("true");
    expect(fila.textContent).not.toContain(CON_FUENTES.respuesta);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(300);
    });
    expect(fila.textContent).toContain("El pase");
    expect(fila.textContent).not.toContain(CON_FUENTES.respuesta);
    expect(screen.queryByText(TEXTOS.aviso)).toBeNull();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_500);
    });
    expect(fila.getAttribute("aria-hidden")).toBeNull();
    expect(within(fila).getByText(CON_FUENTES.respuesta)).toBeTruthy();
    expect(within(fila).getByRole("list", { name: "Fuentes" })).toBeTruthy();
    expect(within(fila).getByText(TEXTOS.aviso)).toBeTruthy();
  });

  it("con prefers-reduced-motion la respuesta aparece entera de una, sin esperar el revelado", async () => {
    vi.useFakeTimers();
    movimientoReducido(true);
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    falsos.estadoAsistente.mockResolvedValue({ habilitado: true });
    render(<PanelAsistente />);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    escribirYEnviar("¿A qué hora es el pase de guardia?");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    const fila = conversacionLog().lastElementChild as HTMLElement;
    expect(fila.getAttribute("aria-hidden")).toBeNull();
    expect(within(fila).getByText(CON_FUENTES.respuesta)).toBeTruthy();
    expect(within(fila).getByText(TEXTOS.aviso)).toBeTruthy();
  });
});

describe("PanelAsistente: errores claros dentro del chat, sin detalles técnicos", () => {
  it("400 por datos de pacientes: el error va debajo del campo, la pregunta vuelve al campo y no queda en el historial", async () => {
    const conDni = "¿Cómo sigo con el paciente Pérez, DNI 30.123.456?";
    falsos.preguntar.mockRejectedValue(new ApiError(400, "Revisá los datos ingresados", { pregunta: PII }));
    await preguntar(conDni);

    expect(await screen.findByText(PII)).toBeTruthy();
    await esperarFinDeConsulta();
    const c = campo();
    expect(c.value).toBe(conDni);
    expect(c.getAttribute("aria-invalid")).toBe("true");
    expect(c.getAttribute("aria-describedby")).toContain("campo-pregunta-error");
    const log = conversacionLog();
    expect(log.textContent).not.toContain("30.123.456");
    expect(within(log).queryByText("Vos")).toBeNull();
    expect(screen.queryByRole("button", { name: "Reintentar" })).toBeNull();
  });

  it("429: burbuja de alerta, la pregunta marcada como no enviada y Reintentar (que respeta la consulta en vuelo)", async () => {
    falsos.preguntar.mockRejectedValueOnce(new ApiError(429, LIMITE));
    await preguntar("¿Sexta pregunta?");

    const log = conversacionLog();
    expect(await within(log).findByText(LIMITE)).toBeTruthy();
    expect(within(log).getByText(TEXTOS.noEnviada)).toBeTruthy();
    await esperarFinDeConsulta();

    // Con otra consulta en vuelo, Reintentar queda deshabilitado.
    const otra = pendiente<RespuestaAsistente>();
    falsos.preguntar.mockReturnValueOnce(otra.promesa);
    escribirYEnviar("¿Otra pregunta?");
    expect((within(log).getByRole("button", { name: "Reintentar" }) as HTMLButtonElement).disabled).toBe(true);
    otra.resolver(NO_ENCONTRADO);
    await esperarFinDeConsulta();

    // Reintentar: vuelve a mandar la misma pregunta y el intento fallido sale del historial.
    falsos.preguntar.mockResolvedValueOnce(CON_FUENTES);
    fireEvent.click(within(log).getByRole("button", { name: "Reintentar" }));
    expect(falsos.preguntar).toHaveBeenLastCalledWith("¿Sexta pregunta?");
    await within(log).findByText(CON_FUENTES.respuesta);
    expect(within(log).queryByText(LIMITE)).toBeNull();
    expect(within(log).queryByText(TEXTOS.noEnviada)).toBeNull();
    expect(within(log).getAllByText("¿Sexta pregunta?")).toHaveLength(1);
  });

  it("429 sin mensaje del servidor: usa el texto propio", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(429, ""));
    await preguntar("¿Algo?");

    expect(await screen.findByText(TEXTOS.limite)).toBeTruthy();
  });

  it("503: el asistente no pudo responder ahora, con Reintentar", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(503, "Service Unavailable"));
    await preguntar("¿Algo?");

    expect(await screen.findByText(TEXTOS.noDisponible)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Reintentar" })).toBeTruthy();
    expect(screen.queryByText("Service Unavailable")).toBeNull();
    expect(screen.queryByText(TEXTOS.noEnviada)).toBeNull();
  });

  it("timeout: tardó demasiado, con Reintentar", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(TIEMPO_AGOTADO, MENSAJES.tiempoAgotado));
    await preguntar("¿Algo?");

    expect(await screen.findByText(TEXTOS.tiempoAgotado)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Reintentar" })).toBeTruthy();
  });

  it("sin conexión: lo dice, con Reintentar", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(SIN_CONEXION, MENSAJES.sinConexion));
    await preguntar("¿Algo?");

    expect(await screen.findByText(MENSAJES.sinConexion)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Reintentar" })).toBeTruthy();
  });

  it("un error inesperado nunca muestra el detalle técnico", async () => {
    falsos.preguntar.mockRejectedValue(new TypeError("Cannot read properties of undefined (reading 'fuentes')"));
    await preguntar("¿Algo?");

    expect(await screen.findByText(MENSAJES.generico)).toBeTruthy();
    expect(screen.queryByText(/Cannot read properties/)).toBeNull();
  });

  it("una sesión vencida (401) no ofrece Reintentar: daría lo mismo", async () => {
    falsos.preguntar.mockRejectedValue(new ApiError(401, MENSAJES.sesionVencida));
    await preguntar("¿Algo?");

    await screen.findByText(MENSAJES.sesionVencida);
    expect(screen.queryByRole("button", { name: "Reintentar" })).toBeNull();
  });
});

describe("PanelAsistente: historial", () => {
  it("dos preguntas seguidas quedan en el historial, en orden", async () => {
    falsos.preguntar.mockResolvedValueOnce(CON_FUENTES).mockResolvedValueOnce(NO_ENCONTRADO);
    await preguntar("¿A qué hora es el pase de guardia?");
    await esperarFinDeConsulta();
    escribirYEnviar("¿Quién ganó el mundial?");
    await esperarFinDeConsulta();

    const texto = conversacionLog().textContent!;
    const orden = [
      "¿A qué hora es el pase de guardia?",
      CON_FUENTES.respuesta,
      "¿Quién ganó el mundial?",
      NO_ENCONTRADO.respuesta,
    ].map((t) => texto.indexOf(t));
    expect(orden.every((i) => i >= 0)).toBe(true);
    expect([...orden].sort((a, b) => a - b)).toEqual(orden);
  });

  it("'Nueva conversación' vacía el historial y vuelven las sugerencias", async () => {
    falsos.preguntar.mockResolvedValue(CON_FUENTES);
    await preguntar("¿A qué hora es el pase de guardia?");
    await esperarFinDeConsulta();

    fireEvent.click(screen.getByRole("button", { name: "Nueva conversación" }));

    const log = conversacionLog();
    expect(within(log).queryByText("¿A qué hora es el pase de guardia?")).toBeNull();
    expect(within(log).queryByText(CON_FUENTES.respuesta)).toBeNull();
    expect(within(log).getByText(TEXTOS.bienvenida)).toBeTruthy();
    expect(screen.getByRole("group", { name: "Preguntas sugeridas" })).toBeTruthy();
    expect(document.activeElement).toBe(campo());
  });

  it(`guarda como máximo ${TOPE_MENSAJES} mensajes: se descartan los más viejos`, async () => {
    falsos.preguntar.mockResolvedValue(NO_ENCONTRADO);
    await habilitado();
    for (let n = 1; n <= 16; n++) {
      escribirYEnviar(`Pregunta ${n}`);
      await esperarFinDeConsulta();
    }

    const log = conversacionLog();
    // 16 preguntas con su respuesta = 32 mensajes: quedan 30 (sale la pregunta 1 con su respuesta).
    expect(within(log).getAllByText("Vos")).toHaveLength(15);
    expect(within(log).getAllByText(NO_ENCONTRADO.respuesta)).toHaveLength(15);
    expect(within(log).queryByText("Pregunta 1")).toBeNull();
    expect(within(log).getByText("Pregunta 2")).toBeTruthy();
    expect(within(log).getByText("Pregunta 16")).toBeTruthy();
  });
});
