import { NextRequest } from "next/server";
import { afterEach, describe, expect, it, vi } from "vitest";

// servidor.ts (de donde sale BACKEND_URL) es "server-only": en los tests no hay entorno de React Server.
vi.mock("server-only", () => ({}));

const { GET, POST } = await import("../../app/api/proxy/[...path]/route");

const BACKEND = "http://localhost:8080";

function pedido(ruta: string, encabezados: Record<string, string> = {}): NextRequest {
  return new NextRequest(`http://localhost:3000/api/proxy/${ruta}`, {
    headers: { cookie: "cc_token=token-de-prueba", ...encabezados },
  });
}

function pedidoPost(ruta: string, conSesion = true): NextRequest {
  return new NextRequest(`http://localhost:3000/api/proxy/${ruta}`, {
    method: "POST",
    headers: { "content-type": "application/json", ...(conSesion ? { cookie: "cc_token=token-de-prueba" } : {}) },
    body: JSON.stringify({ pregunta: "¿Cómo se hace el pase de guardia?" }),
  });
}

function contexto(ruta: string) {
  return { params: Promise.resolve({ path: ruta.split("?")[0].split("/") }) } as never;
}

function fetchQueResponde(respuesta: () => Response) {
  const falso = vi.fn<typeof fetch>(async () => respuesta());
  vi.stubGlobal("fetch", falso);
  return falso;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("proxy /api/proxy/*", () => {
  it("agrega el token de la cookie y reenvía Accept-Language, ruta y consulta", async () => {
    const falso = fetchQueResponde(() => Response.json([]));

    const res = await GET(pedido("biblioteca?q=manos", { "accept-language": "es-AR,es;q=0.9,en;q=0.8" }), contexto("biblioteca"));

    expect(res.status).toBe(200);
    const [url, init] = falso.mock.calls[0];
    expect(url).toBe(`${BACKEND}/api/biblioteca?q=manos`);
    expect(init?.headers).toMatchObject({
      Authorization: "Bearer token-de-prueba",
      "Accept-Language": "es-AR,es;q=0.9,en;q=0.8",
    });
  });

  it("no reenvía un Accept-Language raro", async () => {
    const falso = fetchQueResponde(() => Response.json([]));

    await GET(pedido("biblioteca", { "accept-language": "es".repeat(150) }), contexto("biblioteca"));
    await GET(pedido("biblioteca", { "accept-language": "es<script>" }), contexto("biblioteca"));

    for (const [, init] of falso.mock.calls) {
      expect(init?.headers).not.toHaveProperty("Accept-Language");
    }
  });

  it("pasa el PDF en streaming con sus encabezados, sin esperar a que termine de llegar", async () => {
    let enviar!: ReadableStreamDefaultController<Uint8Array>;
    const cuerpo = new ReadableStream<Uint8Array>({ start: (c) => void (enviar = c) });
    const falso = fetchQueResponde(
      () =>
        new Response(cuerpo, {
          headers: {
            "Content-Type": "application/pdf",
            "Content-Disposition": 'inline; filename="protocolo.pdf"',
            "Cache-Control": "private, no-store",
            "X-Content-Type-Options": "nosniff",
            "Set-Cookie": "otra=1",
            Server: "backend",
          },
        }),
    );
    const navegador = pedido("biblioteca/documentos/5/pdf");

    // El backend todavía no mandó nada: si el proxy esperara el cuerpo entero, esto no resolvería nunca.
    const res = await GET(navegador, contexto("biblioteca/documentos/5/pdf"));

    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toBe("application/pdf");
    expect(res.headers.get("content-disposition")).toBe('inline; filename="protocolo.pdf"');
    expect(res.headers.get("cache-control")).toBe("private, no-store");
    expect(res.headers.get("x-content-type-options")).toBe("nosniff");
    expect(res.headers.get("set-cookie")).toBeNull();
    expect(res.headers.get("server")).toBeNull();
    expect(falso.mock.calls[0][1]?.signal).toBe(navegador.signal);

    const lector = res.body!.getReader();
    enviar.enqueue(new TextEncoder().encode("%PDF-"));
    expect(new TextDecoder().decode((await lector.read()).value)).toBe("%PDF-");
    enviar.enqueue(new TextEncoder().encode("1.4"));
    enviar.close();
    expect(new TextDecoder().decode((await lector.read()).value)).toBe("1.4");
    expect((await lector.read()).done).toBe(true);
  });

  it("un 404 del backend (documento ajeno o inexistente) llega igual al navegador", async () => {
    fetchQueResponde(() => Response.json({ status: 404, mensaje: "No encontramos ese documento.", campos: null }, { status: 404 }));

    const res = await GET(pedido("biblioteca/documentos/7/pdf"), contexto("biblioteca/documentos/7/pdf"));

    expect(res.status).toBe(404);
    await expect(res.json()).resolves.toMatchObject({ mensaje: "No encontramos ese documento." });
  });

  it("un 429 del backend llega con su Retry-After, para saber cuánto esperar", async () => {
    const mensaje = "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo.";
    fetchQueResponde(() =>
      Response.json({ status: 429, mensaje, campos: null }, { status: 429, headers: { "Retry-After": "37" } }),
    );

    const res = await POST(pedidoPost("biblioteca/asistente"), contexto("biblioteca/asistente"));

    expect(res.status).toBe(429);
    expect(res.headers.get("retry-after")).toBe("37");
    await expect(res.json()).resolves.toMatchObject({ mensaje });
  });

  it("sin cookie no llama al backend", async () => {
    const falso = fetchQueResponde(() => Response.json([]));

    const res = await GET(new NextRequest("http://localhost:3000/api/proxy/biblioteca"), contexto("biblioteca"));

    expect(res.status).toBe(401);
    expect(falso).not.toHaveBeenCalled();
  });

  it("no expone la búsqueda de fragmentos del agente: 404, con o sin sesión, sin llamar al backend", async () => {
    const falso = fetchQueResponde(() => Response.json({ fragmentos: [] }));

    for (const ruta of ["biblioteca/asistente/fragmentos", "Biblioteca/Asistente/FRAGMENTOS", "biblioteca/asistente/fragmentos/1"]) {
      const res = await POST(pedidoPost(ruta), contexto(ruta));
      expect(res.status).toBe(404);
      await expect(res.json()).resolves.toEqual({ status: 404, mensaje: "Recurso no encontrado", campos: null });
      expect((await GET(pedido(ruta), contexto(ruta))).status).toBe(404);
    }
    const sinSesion = await POST(pedidoPost("biblioteca/asistente/fragmentos", false), contexto("biblioteca/asistente/fragmentos"));
    expect(sinSesion.status).toBe(404);

    expect(falso).not.toHaveBeenCalled();
  });

  it("el chat del asistente sigue pasando al backend", async () => {
    const falso = fetchQueResponde(() => Response.json({ encontrado: false, respuesta: "No encontré eso.", fuentes: [] }));

    const res = await POST(pedidoPost("biblioteca/asistente"), contexto("biblioteca/asistente"));

    expect(res.status).toBe(200);
    expect(falso.mock.calls[0][0]).toBe(`${BACKEND}/api/biblioteca/asistente`);
    expect(falso.mock.calls[0][1]?.method).toBe("POST");
  });

  it("rechaza segmentos que podrían armar otra ruta", async () => {
    const falso = fetchQueResponde(() => Response.json([]));

    const res = await GET(pedido("biblioteca/x"), { params: Promise.resolve({ path: ["biblioteca", ".."] }) } as never);

    expect(res.status).toBe(400);
    expect(falso).not.toHaveBeenCalled();
  });
});

describe("proxy: desbloqueo de un área ajena (X-Acceso-Area)", () => {
  const conDesbloqueo = (ruta: string, cookies = "cc_area_7=token.de.desbloqueo") =>
    new NextRequest(`http://localhost:3000/api/proxy/${ruta}`, {
      headers: { cookie: `cc_token=token-de-prueba; ${cookies}` },
    });

  it("manda el desbloqueo del área pedida en tareas y avance", async () => {
    const falso = fetchQueResponde(() => Response.json([]));

    await GET(conDesbloqueo("puesto/tareas?sectorId=7"), contexto("puesto/tareas"));
    await GET(conDesbloqueo("puesto/avance?sectorId=7"), contexto("puesto/avance"));

    for (const [, init] of falso.mock.calls) {
      expect(init?.headers).toMatchObject({ "X-Acceso-Area": "token.de.desbloqueo" });
    }
  });

  it("no lo manda para otra área, otra ruta, sin sectorId ni con un valor raro", async () => {
    const falso = fetchQueResponde(() => Response.json([]));

    await GET(conDesbloqueo("puesto/tareas?sectorId=8"), contexto("puesto/tareas"));
    await GET(conDesbloqueo("puesto/tareas"), contexto("puesto/tareas"));
    await GET(conDesbloqueo("puesto/tareas?sectorId=07"), contexto("puesto/tareas"));
    await GET(conDesbloqueo("biblioteca?sectorId=7"), contexto("biblioteca"));
    await GET(conDesbloqueo("puesto/tareas?sectorId=7", "cc_area_7=no%20vale"), contexto("puesto/tareas"));

    expect(falso).toHaveBeenCalledTimes(5);
    for (const [, init] of falso.mock.calls) {
      expect(init?.headers).not.toHaveProperty("X-Acceso-Area");
    }
  });

  it("no lo manda en una escritura", async () => {
    const falso = fetchQueResponde(() => Response.json({}));

    await POST(
      new NextRequest("http://localhost:3000/api/proxy/puesto/tareas?sectorId=7", {
        method: "POST",
        headers: { "content-type": "application/json", cookie: "cc_token=token-de-prueba; cc_area_7=token.de.desbloqueo" },
        body: "{}",
      }),
      contexto("puesto/tareas"),
    );

    expect(falso.mock.calls[0][1]?.headers).not.toHaveProperty("X-Acceso-Area");
  });
});
