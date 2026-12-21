import { NextRequest } from "next/server";
import { afterEach, describe, expect, it, vi } from "vitest";

// servidor.ts (de donde sale BACKEND_URL) es "server-only": en los tests no hay entorno de React Server.
vi.mock("server-only", () => ({}));

const { PUT } = await import("../../app/api/session/area/route");

function pedido(cuerpo: unknown, cookie = "cc_token=token-de-prueba") {
  return new NextRequest("http://localhost:3000/api/session/area", {
    method: "PUT",
    headers: { "content-type": "application/json", cookie },
    body: JSON.stringify(cuerpo),
  });
}

function fetchQueResponde(respuesta: () => Response) {
  const falso = vi.fn<typeof fetch>(async () => respuesta());
  vi.stubGlobal("fetch", falso);
  return falso;
}

const LOGIN = { token: "token.nuevo", expiraEn: "2026-12-22T14:00:00Z", usuario: { id: 9, usuario: "maestranza" } };

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("PUT /api/session/area", () => {
  it("reenvía el código de acceso al backend (sin espacios) y guarda el token nuevo en la cookie", async () => {
    const falso = fetchQueResponde(() => Response.json(LOGIN));

    const res = await PUT(pedido({ sectorId: 2, codigo: " 123CENTRO " }));

    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ usuario: LOGIN.usuario });
    expect(res.headers.get("set-cookie") ?? "").toContain("cc_token=token.nuevo");
    const [url, init] = falso.mock.calls[0];
    expect(url).toBe("http://localhost:8080/api/auth/area");
    expect(JSON.parse(String(init?.body))).toEqual({ sectorId: 2, codigo: "123CENTRO" });
  });

  it("sin código (primera elección o confirmar) manda solo el área: el backend decide si hace falta", async () => {
    const falso = fetchQueResponde(() => Response.json(LOGIN));
    await PUT(pedido({ sectorId: 2 }));
    expect(JSON.parse(String(falso.mock.calls[0][1]?.body))).toEqual({ sectorId: 2 });
  });

  it("el 403 del código y el 429 con su Retry-After pasan tal cual, sin tocar la cookie", async () => {
    fetchQueResponde(() =>
      Response.json({ status: 403, mensaje: "El código de acceso no es válido. Pedíselo a tu referente.", campos: null }, { status: 403 }),
    );
    const invalido = await PUT(pedido({ sectorId: 2, codigo: "otro" }));
    expect(invalido.status).toBe(403);
    expect((await invalido.json()).mensaje).toBe("El código de acceso no es válido. Pedíselo a tu referente.");
    expect(invalido.headers.get("set-cookie")).toBeNull();

    fetchQueResponde(
      () =>
        new Response(JSON.stringify({ status: 429, mensaje: "Probaste demasiados códigos.", campos: null }), {
          status: 429,
          headers: { "content-type": "application/json", "retry-after": "600" },
        }),
    );
    const limite = await PUT(pedido({ sectorId: 2, codigo: "otro" }));
    expect(limite.status).toBe(429);
    expect(limite.headers.get("retry-after")).toBe("600");
    expect(limite.headers.get("set-cookie")).toBeNull();
  });

  it("un código demasiado largo es 400 en su campo, con el mismo mensaje que el backend, sin llamarlo", async () => {
    const falso = fetchQueResponde(() => Response.json(LOGIN));
    const res = await PUT(pedido({ sectorId: 2, codigo: "x".repeat(65) }));
    expect(res.status).toBe(400);
    expect((await res.json()).campos).toEqual({ codigo: "El código es demasiado largo" });
    expect(falso).not.toHaveBeenCalled();
  });
});
