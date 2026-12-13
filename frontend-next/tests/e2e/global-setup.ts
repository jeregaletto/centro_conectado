/**
 * Los e2e necesitan el backend real con los datos de demo (perfil dev). No alcanza con que el proceso arranque:
 * el seed corre después y, si un test entra antes, falla de forma intermitente. Acá esperamos explícitamente a
 * que el seed haya terminado: health UP, login de un usuario de demo y la biblioteca con sus documentos.
 */
const BACKEND = process.env.BACKEND_URL ?? "http://localhost:8080";
const ESPERA_MAXIMA_MS = Number(process.env.E2E_ESPERA_SEED_MS ?? 120_000);
const PAUSA_MS = 1_000;
const DOCUMENTO_DEL_SEED = "Protocolo de pase de guardia";

async function seedListo(): Promise<string | null> {
  const salud = await fetch(`${BACKEND}/actuator/health`);
  if (!salud.ok) return `health ${salud.status}`;

  const login = await fetch(`${BACKEND}/api/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ usuario: "enfermero", password: "Centro2026!" }),
  });
  if (!login.ok) return `login de demo ${login.status}`;
  const { token } = (await login.json()) as { token: string };

  const biblioteca = await fetch(`${BACKEND}/api/biblioteca`, { headers: { Authorization: `Bearer ${token}` } });
  if (!biblioteca.ok) return `biblioteca ${biblioteca.status}`;
  const documentos = (await biblioteca.json()) as { titulo: string }[];
  return documentos.some((d) => d.titulo === DOCUMENTO_DEL_SEED) ? null : "la biblioteca todavía no tiene el seed";
}

export default async function globalSetup() {
  const limite = Date.now() + ESPERA_MAXIMA_MS;
  let ultimo = "sin respuesta";
  while (Date.now() < limite) {
    try {
      const falta = await seedListo();
      if (falta === null) return;
      ultimo = falta;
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
