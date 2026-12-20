import { NextResponse, type NextRequest } from "next/server";

import { MENSAJES } from "@/lib/api/errores";
import { mismoOrigen } from "@/lib/api/origen";
import { BACKEND_URL } from "@/lib/api/servidor";
import { COOKIE_TOKEN, cookieAccesoArea } from "@/lib/sesion";

/**
 * Proxy del navegador al backend: /api/proxy/pedidos/3 → BACKEND_URL/api/pedidos/3
 * Lee el JWT de la cookie HttpOnly y lo manda en Authorization. El token nunca llega al JS del cliente.
 * La autorización real la hace el backend: acá solo se reenvía.
 * La respuesta pasa en streaming (un PDF no se carga entero en memoria) y, si el navegador corta, se corta
 * también el pedido al backend. Accept-Language viaja para que los mensajes de validación salgan en castellano, y
 * Retry-After vuelve para que, después de un 429, se sepa cuántos segundos esperar.
 */

const ENCABEZADOS_RESPUESTA = [
  "content-type",
  "content-disposition",
  "cache-control",
  "x-content-type-options",
  "retry-after",
];
const SEGMENTO_VALIDO = /^[A-Za-z0-9._~-]+$/;
/** Lista de idiomas razonable ("es-AR,es;q=0.9,en;q=0.8"): sin saltos de línea ni valores enormes. */
const IDIOMAS_VALIDOS = /^[A-Za-z0-9,;=.* -]{1,200}$/;
/**
 * Rutas del backend que el navegador no necesita. Fragmentos la usa solo el agente (servicio en Python), que llama
 * a Spring directo con el JWT. Cerrarla acá reduce la superficie: aun con el cupo de preguntas, se podría bajar la
 * biblioteca de a poco. Responde 404 como una ruta inexistente, con o sin sesión, y no llega al backend.
 */
const RUTAS_SOLO_SERVIDOR = ["biblioteca/asistente/fragmentos"];

/**
 * Lecturas de tareas y avance de un área. Si la persona desbloqueó esa área (cookie HttpOnly cc_area_<id>), el
 * token va en X-Acceso-Area. Solo GET y solo el área del parámetro sectorId: el backend lo valida igual.
 */
const RUTAS_CON_ACCESO_AREA = ["puesto/tareas", "puesto/avance"];
const ID_VALIDO = /^[1-9][0-9]{0,17}$/;
const TOKEN_VALIDO = /^[A-Za-z0-9_.-]{1,2000}$/;

function accesoArea(request: NextRequest, metodo: string, path: string[]): string | null {
  if (metodo !== "GET" || !RUTAS_CON_ACCESO_AREA.includes(path.join("/").toLowerCase())) return null;
  const sectorId = request.nextUrl.searchParams.get("sectorId");
  if (!sectorId || !ID_VALIDO.test(sectorId)) return null;
  const token = request.cookies.get(cookieAccesoArea(sectorId))?.value;
  return token && TOKEN_VALIDO.test(token) ? token : null;
}

function soloServidor(path: string[]): boolean {
  const ruta = path.join("/").toLowerCase();
  return RUTAS_SOLO_SERVIDOR.some((r) => ruta === r || ruta.startsWith(`${r}/`));
}

function error(status: number, mensaje: string, statusHttp = status) {
  return NextResponse.json({ status, mensaje, campos: null }, { status: statusHttp });
}

async function reenviar(request: NextRequest, ctx: RouteContext<"/api/proxy/[...path]">): Promise<Response> {
  const metodo = request.method.toUpperCase();
  if (metodo !== "GET" && !mismoOrigen(request.headers)) return error(403, MENSAJES.sinPermiso);

  const { path } = await ctx.params;
  // Segmentos ya decodificados por Next: solo caracteres seguros, nada de "..", "/" o "%".
  if (path.length === 0 || path.some((s) => !SEGMENTO_VALIDO.test(s) || s === "." || s === "..")) {
    return error(400, "Ruta inválida");
  }
  if (soloServidor(path)) return error(404, "Recurso no encontrado");

  const token = request.cookies.get(COOKIE_TOKEN)?.value;
  if (!token) return error(401, MENSAJES.sesionVencida);

  const destino = `${BACKEND_URL}/api/${path.join("/")}${request.nextUrl.search}`;
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    Accept: request.headers.get("accept") ?? "application/json",
  };
  const tipo = request.headers.get("content-type");
  if (tipo) headers["Content-Type"] = tipo;
  const desbloqueo = accesoArea(request, metodo, path);
  if (desbloqueo) headers["X-Acceso-Area"] = desbloqueo;
  const idiomas = request.headers.get("accept-language");
  if (idiomas && IDIOMAS_VALIDOS.test(idiomas)) headers["Accept-Language"] = idiomas;

  let res: Response;
  try {
    res = await fetch(destino, {
      method: metodo,
      headers,
      body: metodo === "GET" || metodo === "HEAD" ? undefined : await request.arrayBuffer(),
      cache: "no-store",
      redirect: "manual",
      signal: request.signal,
    });
  } catch {
    return error(0, MENSAJES.sinConexion, 503);
  }

  const salidaHeaders = new Headers();
  for (const h of ENCABEZADOS_RESPUESTA) {
    const v = res.headers.get(h);
    if (v) salidaHeaders.set(h, v);
  }
  // Sin leer el cuerpo: se reenvía el stream tal como llega del backend.
  const cuerpo = res.status === 204 || res.status === 304 ? null : res.body;
  const salida = new NextResponse(cuerpo, { status: res.status, headers: salidaHeaders });
  // Token vencido o inválido: lo sacamos para que el próximo pedido vaya directo al login.
  if (res.status === 401) salida.cookies.set({ name: COOKIE_TOKEN, value: "", httpOnly: true, path: "/", maxAge: 0 });
  return salida;
}

export const GET = reenviar;
export const POST = reenviar;
export const PUT = reenviar;
export const PATCH = reenviar;
export const DELETE = reenviar;
