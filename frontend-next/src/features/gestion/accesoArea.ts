import { crearHttp } from "@/lib/api/client";
import { esApiError, mensajeAmigable } from "@/lib/api/errores";
import type { AreaDesbloqueada } from "@/lib/tipos";

/** Habla con el Route Handler /api/session/acceso-area: solo ese handler toca la cookie del desbloqueo. */
const httpSesion = crearHttp({ base: "/api" });

export function desbloquearArea(sectorId: number, codigo: string): Promise<AreaDesbloqueada> {
  return httpSesion.pedir<AreaDesbloqueada>("POST", "/session/acceso-area", {
    sectorId,
    codigo,
  });
}

/**
 * Mensaje para el cuadro del código. El 403 (código inválido) y el 429 (demasiados intentos) traen un mensaje
 * propio del backend que sirve tal cual; el resto, el mensaje común.
 */
export function mensajeCodigo(e: unknown): string {
  if (esApiError(e) && (e.status === 400 || e.status === 403 || e.status === 429)) {
    return e.campos?.codigo ?? e.mensaje;
  }
  return mensajeAmigable(e);
}
