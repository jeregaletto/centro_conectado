// Hook PreToolUse: bloquea toda herramienta que nombre un archivo .env (backend/.env, .env.local, .env.example...).
// Revisa el comando de las herramientas de shell (Bash, PowerShell) y las rutas de las de archivos. No revisa el
// texto que se escribe ni el patrón que busca Grep: mencionar process.env en el código no es leer un .env.
// Complementa los deny de .claude/settings.json. Es una barrera contra accidentes, no contra quien quiera evitarla.
// Salida 2 = bloquear (Claude Code le muestra el motivo de stderr al modelo).
import { readFileSync } from "node:fs";

const NOMBRA_ENV = /(^|[^A-Za-z0-9_])\.env([^A-Za-z0-9_]|$)/;
const CAMPOS = ["command", "file_path", "notebook_path", "path", "glob"];

function bloquear(motivo) {
  process.stderr.write(`${motivo}\n`);
  process.exit(2);
}

let entrada;
try {
  entrada = JSON.parse(readFileSync(0, "utf8"));
} catch {
  bloquear("Hook de .env: no pude leer la entrada de la herramienta. Bloqueado por las dudas.");
}

const datos = entrada?.tool_input ?? {};
const nombrado = CAMPOS.map((campo) => datos[campo]).find((v) => typeof v === "string" && NOMBRA_ENV.test(v));
if (nombrado !== undefined) {
  bloquear(
    "Bloqueado: la herramienta nombra un archivo .env. Regla del repo: nunca leer, mostrar ni pedir .env ni " +
      "ninguna key. Si algo la necesita, frená y avisale al usuario.",
  );
}
process.exit(0);
