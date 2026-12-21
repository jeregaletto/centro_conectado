import { describe, expect, it, vi } from "vitest";

import { crearHttp, qs } from "@/lib/api/client";
import { ApiError, MENSAJES, SIN_CONEXION, TIEMPO_AGOTADO, mensajeAmigable, mensajeConMotivo } from "@/lib/api/errores";
import { crearApi } from "@/lib/api";

function respuesta(status: number, cuerpo?: unknown, tipo = "application/json"): Response {
  return new Response(cuerpo === undefined ? null : typeof cuerpo === "string" ? cuerpo : JSON.stringify(cuerpo), {
    status,
    headers: { "Content-Type": tipo },
  });
}

describe("qs", () => {
  it("ignora vacíos", () => {
    expect(qs({ a: 1, b: undefined, c: null, d: "", e: false })).toBe("?a=1&e=false");
    expect(qs({})).toBe("");
    expect(qs()).toBe("");
  });
});

describe("crearHttp", () => {
  it("manda método, ruta, JSON y encabezados", async () => {
    const fetchFalso = vi.fn<typeof fetch>(async () => respuesta(200, { id: 1 }));
    const http = crearHttp({ base: "/api/proxy", encabezados: () => ({ Authorization: "Bearer x" }), fetch: fetchFalso });
    const api = crearApi(http);

    await expect(api.pedidos.cambiarEstado(3, "RECHAZADO", "falta stock")).resolves.toEqual({ id: 1 });

    const [url, init] = fetchFalso.mock.calls[0];
    expect(url).toBe("/api/proxy/pedidos/3/estado");
    expect(init?.method).toBe("PATCH");
    expect(init?.body).toBe(JSON.stringify({ estado: "RECHAZADO", comentario: "falta stock" }));
    expect(init?.headers).toMatchObject({ Authorization: "Bearer x", "Content-Type": "application/json" });
  });

  it("204 devuelve undefined", async () => {
    const http = crearHttp({ base: "", fetch: async () => new Response(null, { status: 204 }) });
    await expect(crearApi(http).avisos.eliminar(4)).resolves.toBeUndefined();
  });

  it("un 429 guarda los segundos del Retry-After; sin encabezado o con uno raro, null", async () => {
    const conEncabezado = (valor: string | null) =>
      crearHttp({
        base: "",
        fetch: async () =>
          new Response(JSON.stringify({ status: 429, mensaje: "Probaste demasiados códigos.", campos: null }), {
            status: 429,
            headers: { "Content-Type": "application/json", ...(valor === null ? {} : { "Retry-After": valor }) },
          }),
      });
    const error = (valor: string | null): Promise<ApiError> =>
      conEncabezado(valor)
        .pedir("GET", "/x")
        .then(() => new ApiError(200, "sin error"))
        .catch((e: unknown) => e as ApiError);

    expect(await error("600")).toMatchObject({ status: 429, reintentarEnSegundos: 600 });
    expect((await error(null)).reintentarEnSegundos).toBeNull();
    expect((await error("Wed, 21 Oct 2026 07:28:00 GMT")).reintentarEnSegundos).toBeNull();
    expect((await error("0")).reintentarEnSegundos).toBeNull();
  });

  it("convierte el ErrorResponse del backend en ApiError con campos", async () => {
    const http = crearHttp({
      base: "",
      fetch: async () =>
        respuesta(400, { status: 400, mensaje: "Revisá los datos ingresados", campos: { asunto: "no debe estar vacío" } }),
    });
    const err = await crearApi(http).pedidos.detalle(1).catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err).toMatchObject({ status: 400, mensaje: "Revisá los datos ingresados", campos: { asunto: "no debe estar vacío" } });
  });

  it("sin red → status 0 con mensaje de conexión", async () => {
    const http = crearHttp({ base: "", fetch: async () => { throw new TypeError("Failed to fetch"); } });
    const err = await crearApi(http).inicio.obtener().catch((e: unknown) => e);
    expect(err).toMatchObject({ status: SIN_CONEXION });
    expect(mensajeAmigable(err)).toBe(MENSAJES.sinConexion);
  });

  it("el proxy avisa backend caído con status 0 en el cuerpo", async () => {
    const http = crearHttp({ base: "", fetch: async () => respuesta(503, { status: 0, mensaje: MENSAJES.sinConexion }) });
    const err = await crearApi(http).inicio.obtener().catch((e: unknown) => e);
    expect(err).toMatchObject({ status: 0 });
  });

  it("401 llama a alNoAutorizado", async () => {
    const alNoAutorizado = vi.fn();
    const http = crearHttp({ base: "", alNoAutorizado, fetch: async () => respuesta(401, { status: 401, mensaje: "x" }) });
    await expect(crearApi(http).auth.me()).rejects.toBeInstanceOf(ApiError);
    expect(alNoAutorizado).toHaveBeenCalledOnce();
  });

  it("con timeoutMs corta el pedido y falla con TIEMPO_AGOTADO (el asistente lo usa)", async () => {
    const fetchQueNoResponde = vi.fn<typeof fetch>(
      (_url, init) =>
        new Promise<Response>((_ok, falla) => {
          init?.signal?.addEventListener("abort", () => falla(init.signal?.reason));
        }),
    );
    const http = crearHttp({ base: "", fetch: fetchQueNoResponde });

    const err = await http.pedir("POST", "/biblioteca/asistente", { pregunta: "x" }, { timeoutMs: 20 }).catch((e: unknown) => e);

    expect(err).toBeInstanceOf(ApiError);
    expect(err).toMatchObject({ status: TIEMPO_AGOTADO, mensaje: MENSAJES.tiempoAgotado });
    expect(mensajeAmigable(err)).toBe(MENSAJES.tiempoAgotado);
  });

  it("preguntar al asistente manda la pregunta con un tiempo máximo", async () => {
    const fetchFalso = vi.fn<typeof fetch>(async () => respuesta(200, { encontrado: false, respuesta: "x", fuentes: [] }));
    const api = crearApi(crearHttp({ base: "/api/proxy", fetch: fetchFalso }));

    await api.biblioteca.preguntar("¿A qué hora es el pase?");

    const [url, init] = fetchFalso.mock.calls[0];
    expect(url).toBe("/api/proxy/biblioteca/asistente");
    expect(init?.method).toBe("POST");
    expect(init?.body).toBe(JSON.stringify({ pregunta: "¿A qué hora es el pase?" }));
    expect(init?.signal).toBeInstanceOf(AbortSignal);
  });

  it("error no JSON", async () => {
    const http = crearHttp({ base: "", fetch: async () => respuesta(502, "Bad gateway", "text/plain") });
    const err = await crearApi(http).inicio.obtener().catch((e: unknown) => e);
    expect(err).toMatchObject({ status: 502, campos: null });
  });
});

describe("mensajeAmigable", () => {
  it("403 nunca se muestra como error técnico", () => {
    expect(mensajeAmigable(new ApiError(403, "Access Denied"))).toBe("Tu rol no tiene permiso para esta acción");
  });
  it("con motivo: un 403 de regla de negocio muestra lo que dice el backend; sin mensaje, el genérico", () => {
    const motivo = "No podés publicar «Urgente». Lo habilita la facultad «Publica urgentes», que asigna Gestión.";
    expect(mensajeConMotivo(new ApiError(403, motivo))).toBe(motivo);
    expect(mensajeConMotivo(new ApiError(403, ""))).toBe(MENSAJES.sinPermiso);
    expect(mensajeConMotivo(new ApiError(500, "NullPointerException"))).toBe(MENSAJES.generico);
  });
  it("respeta el mensaje del backend en 400/404/409", () => {
    expect(mensajeAmigable(new ApiError(404, "No existe el pedido 9"))).toBe("No existe el pedido 9");
  });
  it("500 y errores que no son de la API → genérico", () => {
    expect(mensajeAmigable(new ApiError(500, "NullPointerException"))).toBe(MENSAJES.generico);
    expect(mensajeAmigable(new Error("x"))).toBe(MENSAJES.generico);
  });
});
