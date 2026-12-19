/**
 * Los e2e necesitan el backend real con los datos de demo (perfil dev). No alcanza con que el proceso arranque:
 * el seed corre después y, si un test entra antes, falla de forma intermitente. Acá esperamos explícitamente a
 * que el seed haya terminado:
 * 1. /actuator/health/readiness en UP: Spring lo pone recién después de los ApplicationRunner (el seed).
 *    Se espera esto y no el login, porque cada login fallido suma un intento y a los 5 el usuario se bloquea.
 * 2. Un solo login de demo y la biblioteca con sus documentos, como confirmación.
 */
const BACKEND = process.env.BACKEND_URL ?? "http://localhost:8080";
const ESPERA_MAXIMA_MS = Number(process.env.E2E_ESPERA_SEED_MS ?? 120_000);
const PAUSA_MS = 1_000;
const DOCUMENTO_DEL_SEED = "Protocolo de pase de guardia";

async function esperarListo(limite: number): Promise<void> {
  let ultimo = "sin respuesta";
  while (Date.now() < limite) {
    try {
      const res = await fetch(`${BACKEND}/actuator/health/readiness`);
      if (res.ok) return;
      ultimo = `readiness ${res.status}`;
    } catch (e) {
      ultimo = String(e);
    }
    await new Promise((ok) => setTimeout(ok, PAUSA_MS));
  }
  throw new Error(
    `El backend en ${BACKEND} no terminó de arrancar con los datos de demo en ${ESPERA_MAXIMA_MS / 1000} s ` +
      `(último estado: ${ultimo}). Levantalo con "cd backend && mvn spring-boot:run" antes de correr los e2e.`,
  );
}

export default async function globalSetup() {
  await esperarListo(Date.now() + ESPERA_MAXIMA_MS);

  const login = await fetch(`${BACKEND}/api/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ usuario: "terapista", password: "Centro2026!" }),
  });
  if (!login.ok) {
    throw new Error(`El backend está listo pero el login de demo falló (${login.status}): ¿corre con el perfil dev y app.seed=true?`);
  }
  const { token } = (await login.json()) as { token: string };
  const biblioteca = await fetch(`${BACKEND}/api/biblioteca`, { headers: { Authorization: `Bearer ${token}` } });
  const documentos = biblioteca.ok ? ((await biblioteca.json()) as { titulo: string }[]) : [];
  if (!documentos.some((d) => d.titulo === DOCUMENTO_DEL_SEED)) {
    throw new Error(`El backend está listo pero la biblioteca no tiene los documentos de demo (${biblioteca.status}).`);
  }
}
