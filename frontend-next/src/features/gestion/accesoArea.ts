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

const HORA = new Intl.DateTimeFormat("es-AR", { hour: "2-digit", minute: "2-digit", hourCycle: "h23" });

/**
 * Mensaje para el cuadro del código. El 403 (código inválido) trae un mensaje propio del backend que sirve tal
 * cual. El 429 (demasiados intentos) dice a qué hora se puede volver a probar, con el Retry-After. El resto, el
 * mensaje común.
 */
export function mensajeCodigo(e: unknown, ahora: number = Date.now()): string {
  if (esApiError(e) && e.status === 429 && e.reintentarEnSegundos) {
    const hora = HORA.format(new Date(ahora + e.reintentarEnSegundos * 1000));
    const minutos = Math.ceil(e.reintentarEnSegundos / 60);
    return `Probaste demasiados códigos. Podés volver a probar a las ${hora} (en ${minutos} min).`;
  }
  if (esApiError(e) && (e.status === 400 || e.status === 403 || e.status === 429)) {
    return e.campos?.codigo ?? e.mensaje;
  }
  return mensajeAmigable(e);
}
