import { NextResponse, type NextRequest } from "next/server";

import { opcionesCookie } from "@/lib/api/cookies";
import { MENSAJES } from "@/lib/api/errores";
import { mismoOrigen } from "@/lib/api/origen";
import { BACKEND_URL } from "@/lib/api/servidor";
import { elegirAreaSchema } from "@/features/area/schema";
import { COOKIE_RECORDAR, COOKIE_TOKEN } from "@/lib/sesion";
import type { LoginResponse } from "@/lib/tipos";

/**
 * PUT /api/session/area → la persona confirma su área o elige otra (PUT /api/auth/area del backend), con el código de
 * acceso del área nueva cuando cambia (lo exige y lo valida el backend).
 * El backend invalida los tokens anteriores (llevan el área vieja) y devuelve uno nuevo: acá se guarda en la
 * cookie HttpOnly, con la misma duración que la anterior. Responde { usuario }; el token nunca va al navegador.
 */

function error(status: number, mensaje: string, campos: Record<string, string> | null = null, statusHttp = status) {
  return NextResponse.json({ status, mensaje, campos }, { status: statusHttp });
}

function esLoginResponse(x: unknown): x is LoginResponse {
  if (typeof x !== "object" || x === null) return false;
  const r = x as Record<string, unknown>;
  return typeof r.token === "string" && typeof r.expiraEn === "string" && typeof r.usuario === "object" && r.usuario !== null;
}

export async function PUT(request: NextRequest) {
  if (!mismoOrigen(request.headers)) return error(403, MENSAJES.sinPermiso);
  const token = request.cookies.get(COOKIE_TOKEN)?.value;
  if (!token) return error(401, MENSAJES.sesionVencida);

  let cuerpo: unknown;
  try {
    cuerpo = await request.json();
  } catch {
    return error(400, "Revisá los datos ingresados");
  }
  const datos = elegirAreaSchema.safeParse(cuerpo);
  if (!datos.success) {
    const problema = datos.error.issues[0];
    const campo = problema?.path[0] === "codigo" ? "codigo" : "sectorId";
    return error(400, "Revisá los datos ingresados", { [campo]: problema?.message ?? "Elegí tu área" });
  }
  // El código va solo si vino: el backend decide si hace falta y lo valida (nunca acá).
  const pedido = datos.data.codigo ? { sectorId: datos.data.sectorId, codigo: datos.data.codigo } : { sectorId: datos.data.sectorId };

  let res: Response;
  try {
    res = await fetch(`${BACKEND_URL}/api/auth/area`, {
      method: "PUT",
      headers: { "Content-Type": "application/json", Accept: "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify(pedido),
      cache: "no-store",
    });
  } catch {
    return error(0, MENSAJES.sinConexion, null, 503);
  }

  const respuesta: unknown = await res.json().catch(() => null);
  if (!res.ok) {
    const salida = NextResponse.json(respuesta ?? { status: res.status, mensaje: MENSAJES.generico, campos: null }, {
      status: res.status,
    });
    // Después de un 429 (demasiados códigos), el navegador necesita saber cuánto esperar: solo segundos enteros.
    const reintentar = res.headers.get("retry-after");
    if (reintentar && /^\d{1,6}$/.test(reintentar)) salida.headers.set("retry-after", reintentar);
    return salida;
  }
  if (!esLoginResponse(respuesta)) return error(502, MENSAJES.generico);

  const recordar = request.cookies.get(COOKIE_RECORDAR)?.value === "1";
  const salida = NextResponse.json({ usuario: respuesta.usuario });
  salida.cookies.set({
    ...opcionesCookie(),
    name: COOKIE_TOKEN,
    value: respuesta.token,
    ...(recordar ? { expires: new Date(respuesta.expiraEn) } : {}),
  });
  if (recordar) {
    salida.cookies.set({ ...opcionesCookie(), name: COOKIE_RECORDAR, value: "1", expires: new Date(respuesta.expiraEn) });
  }
  return salida;
}
