import { NextRequest } from "next/server";
import { afterEach, describe, expect, it, vi } from "vitest";

// servidor.ts (de donde sale BACKEND_URL) es "server-only": en los tests no hay entorno de React Server.
vi.mock("server-only", () => ({}));

const { POST } = await import("../../app/api/session/acceso-area/route");

function pedido(cuerpo: unknown, cookie = "cc_token=token-de-prueba") {
  return new NextRequest("http://localhost:3000/api/session/acceso-area", {
    method: "POST",
    headers: { "content-type": "application/json", cookie },
    body: JSON.stringify(cuerpo),
  });
}

function fetchQueResponde(respuesta: () => Response) {
  const falso = vi.fn<typeof fetch>(async () => respuesta());
  vi.stubGlobal("fetch", falso);
  return falso;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("POST /api/session/acceso-area", () => {
  it("guarda el desbloqueo en una cookie HttpOnly del área y no devuelve el token", async () => {
    const falso = fetchQueResponde(() =>
      Response.json({ sectorId: 7, sectorNombre: "Traumatología", token: "token.de.desbloqueo", expiraEn: "2026-12-20T14:00:00Z" }),
    );

    const res = await POST(pedido({ sectorId: 7, codigo: " CODIGO " }));

    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ sectorId: 7, sectorNombre: "Traumatología", expiraEn: "2026-12-20T14:00:00Z" });
    const cookie = res.headers.get("set-cookie") ?? "";
    expect(cookie).toContain("cc_area_7=token.de.desbloqueo");
    expect(cookie.toLowerCase()).toContain("httponly");
    const [url, init] = falso.mock.calls[0];
    expect(url).toBe("http://localhost:8080/api/puesto/acceso-area");
    expect(JSON.parse(String(init?.body))).toEqual({ sectorId: 7, codigo: "CODIGO" });
  });

  it("un código inválido (403) y el 429 con su Retry-After pasan tal cual, sin cookie", async () => {
    fetchQueResponde(() => Response.json({ status: 403, mensaje: "El código de acceso no es válido.", campos: null }, { status: 403 }));
    const invalido = await POST(pedido({ sectorId: 7, codigo: "otro" }));
    expect(invalido.status).toBe(403);
    expect((await invalido.json()).mensaje).toBe("El código de acceso no es válido.");
    expect(invalido.headers.get("set-cookie")).toBeNull();

    fetchQueResponde(
      () =>
        new Response(JSON.stringify({ status: 429, mensaje: "Probaste demasiados códigos.", campos: null }), {
          status: 429,
          headers: { "content-type": "application/json", "retry-after": "600" },
        }),
    );
    const limite = await POST(pedido({ sectorId: 7, codigo: "otro" }));
    expect(limite.status).toBe(429);
    expect(limite.headers.get("retry-after")).toBe("600");
    expect(limite.headers.get("set-cookie")).toBeNull();
  });

  it("sin código no llama al backend: 400 con el mismo mensaje que el backend", async () => {
    const falso = fetchQueResponde(() => Response.json({}));
    const res = await POST(pedido({ sectorId: 7, codigo: "  " }));
    expect(res.status).toBe(400);
    expect((await res.json()).campos).toEqual({ codigo: "Ingresá el código de acceso" });
    expect(falso).not.toHaveBeenCalled();
  });

  it("sin sesión es 401 y no llama al backend", async () => {
    const falso = fetchQueResponde(() => Response.json({}));
    const res = await POST(pedido({ sectorId: 7, codigo: "x" }, ""));
    expect(res.status).toBe(401);
    expect(falso).not.toHaveBeenCalled();
  });
});
