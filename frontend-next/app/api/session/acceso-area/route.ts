import { NextResponse, type NextRequest } from "next/server";

import { accesoAreaSchema } from "@/features/gestion/schema";
import { opcionesCookie } from "@/lib/api/cookies";
import { MENSAJES } from "@/lib/api/errores";
import { mismoOrigen } from "@/lib/api/origen";
import { BACKEND_URL } from "@/lib/api/servidor";
import { COOKIE_TOKEN, cookieAccesoArea } from "@/lib/sesion";
import type { AreaDesbloqueada } from "@/lib/tipos";

/**
 * POST /api/session/acceso-area → código de acceso para ver un área ajena en solo lectura
 * (POST /api/puesto/acceso-area del backend, que compara el código y limita los intentos).
 * El token de desbloqueo queda en una cookie HttpOnly de esa área, que vence con él; el proxy lo manda en
 * X-Acceso-Area. Responde { sectorId, sectorNombre, expiraEn }: el token nunca va al navegador.
 */

function error(status: number, mensaje: string, campos: Record<string, string> | null = null, statusHttp = status) {
  return NextResponse.json({ status, mensaje, campos }, { status: statusHttp });
}

interface RespuestaBackend extends AreaDesbloqueada {
  token: string;
}

function esRespuesta(x: unknown): x is RespuestaBackend {
  if (typeof x !== "object" || x === null) return false;
  const r = x as Record<string, unknown>;
  return (
    typeof r.sectorId === "number" &&
    typeof r.sectorNombre === "string" &&
    typeof r.token === "string" &&
    typeof r.expiraEn === "string" &&
    !Number.isNaN(Date.parse(r.expiraEn))
  );
}

export async function POST(request: NextRequest) {
  if (!mismoOrigen(request.headers)) return error(403, MENSAJES.sinPermiso);
  const token = request.cookies.get(COOKIE_TOKEN)?.value;
  if (!token) return error(401, MENSAJES.sesionVencida);

  let cuerpo: unknown;
  try {
    cuerpo = await request.json();
  } catch {
    return error(400, "Revisá los datos ingresados");
  }
  const datos = accesoAreaSchema.safeParse(cuerpo);
  if (!datos.success) {
    const campo = String(datos.error.issues[0]?.path[0] ?? "codigo");
    return error(400, "Revisá los datos ingresados", {
      [campo]: datos.error.issues[0]?.message ?? "Revisá los datos ingresados",
    });
  }

  let res: Response;
  try {
    res = await fetch(`${BACKEND_URL}/api/puesto/acceso-area`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify(datos.data),
      cache: "no-store",
    });
  } catch {
    return error(0, MENSAJES.sinConexion, null, 503);
  }

  const respuesta: unknown = await res.json().catch(() => null);
  if (!res.ok) {
    const salida = NextResponse.json(
      respuesta ?? {
        status: res.status,
        mensaje: MENSAJES.generico,
        campos: null,
      },
      {
        status: res.status,
      },
    );
    const reintentar = res.headers.get("retry-after");
    if (reintentar && /^\d{1,6}$/.test(reintentar)) salida.headers.set("retry-after", reintentar);
    return salida;
  }
  if (!esRespuesta(respuesta)) return error(502, MENSAJES.generico);

  const salida = NextResponse.json<AreaDesbloqueada>({
    sectorId: respuesta.sectorId,
    sectorNombre: respuesta.sectorNombre,
    expiraEn: respuesta.expiraEn,
  });
  salida.cookies.set({
    ...opcionesCookie(),
    name: cookieAccesoArea(respuesta.sectorId),
    value: respuesta.token,
    expires: new Date(respuesta.expiraEn),
  });
  return salida;
}
