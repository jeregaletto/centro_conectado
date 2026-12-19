/**
 * Opciones comunes de las cookies de sesión. HttpOnly siempre: el JavaScript del navegador nunca las ve.
 * Secure en producción (HTTPS). COOKIE_SECURE=false solo para probar el build desde el celular por http://IP.
 */
export function opcionesCookie() {
  return {
    httpOnly: true,
    secure: process.env.COOKIE_SECURE ? process.env.COOKIE_SECURE === "true" : process.env.NODE_ENV === "production",
    sameSite: "lax" as const,
    path: "/",
  };
}
