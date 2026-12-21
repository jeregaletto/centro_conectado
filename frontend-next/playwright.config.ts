import { defineConfig, devices } from "@playwright/test";

const PUERTO = Number(process.env.PUERTO_E2E ?? 3000);

/**
 * Los e2e corren contra el backend real (http://localhost:8080, perfil dev con datos de demo)
 * y contra la app ya compilada (correr `npm run build` antes).
 * Un solo worker: los escenarios comparten la base de datos de demo.
 */
export default defineConfig({
  testDir: "./tests/e2e",
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [["list"], ["html", { open: "never" }]],
  globalSetup: "./tests/e2e/global-setup.ts",
  use: {
    baseURL: `http://localhost:${PUERTO}`,
    locale: "es-AR",
    timezoneId: "America/Argentina/Buenos_Aires",
    // Sin movimiento: las capturas salen estables y nada espera a una animación. tests/e2e/movimiento.spec.ts
    // comprueba que con "reduce" no quedan transiciones activas (y, como control, que sin "reduce" sí las hay).
    reducedMotion: "reduce",
    trace: "retain-on-failure",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
  webServer: {
    command: `npm run start -- -p ${PUERTO}`,
    url: `http://localhost:${PUERTO}/login`,
    reuseExistingServer: !process.env.CI,
    timeout: 120_000,
  },
});
