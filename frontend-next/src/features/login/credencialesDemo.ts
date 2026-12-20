import "server-only";

import { USUARIOS_DEMO, type UsuarioDemo } from "./demo";

/** Lo que el login necesita para el selector de usuarios de prueba. */
export interface DatosDemo {
  usuarios: readonly UsuarioDemo[];
  password: string;
}

/** Contraseña de los usuarios del seed (DataSeeder). Ficticia: solo sirve contra una base de demo. */
const PASSWORD_DEMO = "Centro2026!";

/**
 * Selector de usuarios de prueba en el login. Solo con MODO_DEMO=true: sin definir o con cualquier otro valor
 * queda apagado, también en desarrollo. Este módulo es solo de servidor ("server-only"): la contraseña de demo
 * llega al navegador únicamente cuando el modo demo está prendido, como prop de la página de login.
 */
export function datosDemo(): DatosDemo | null {
  if (process.env.MODO_DEMO !== "true") return null;
  return { usuarios: USUARIOS_DEMO, password: PASSWORD_DEMO };
}
