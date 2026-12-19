/** Nombre de la cookie HttpOnly que guarda el JWT. Solo la leen el servidor de Next y el proxy. */
export const COOKIE_TOKEN = "cc_token";

/**
 * Marca HttpOnly de "Mantener la sesión". Cuando el token se renueva (cambio de área), la cookie nueva
 * dura lo mismo que la que reemplaza: persistente si se tildó, de sesión si no (tablet compartida).
 */
export const COOKIE_RECORDAR = "cc_recordar";

/** Única clave que la app escribe en localStorage: códigos de mensajes anónimos del buzón. */
export const CLAVE_CODIGOS_BUZON = "cc.buzon.codigos";

export const PASSWORD_DEMO = "Centro2026!";
