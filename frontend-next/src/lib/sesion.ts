/** Nombre de la cookie HttpOnly que guarda el JWT. Solo la leen el servidor de Next y el proxy. */
export const COOKIE_TOKEN = "cc_token";

/**
 * Marca HttpOnly de "Mantener la sesión". Cuando el token se renueva (cambio de área), la cookie nueva
 * dura lo mismo que la que reemplaza: persistente si se tildó, de sesión si no (tablet compartida).
 */
export const COOKIE_RECORDAR = "cc_recordar";

/**
 * Prefijo de las cookies HttpOnly con el desbloqueo de un área ajena (cc_area_<id>): un token firmado por el
 * backend, de solo lectura y corto. Solo las leen el Route Handler que las crea y el proxy, que lo manda en
 * X-Acceso-Area. El backend lo valida en cada pedido.
 */
export const PREFIJO_COOKIE_ACCESO_AREA = "cc_area_";

/** Cookie con el desbloqueo de un área. */
export function cookieAccesoArea(sectorId: number | string): string {
  return `${PREFIJO_COOKIE_ACCESO_AREA}${sectorId}`;
}

/** Única clave que la app escribe en localStorage: códigos de mensajes anónimos del buzón. */
export const CLAVE_CODIGOS_BUZON = "cc.buzon.codigos";
