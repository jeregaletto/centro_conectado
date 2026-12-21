import type { Config } from "tailwindcss";

/**
 * Identidad del Centro: bordó, grises y fondo claro (ver "Estilo" en el README). No inventar colores nuevos:
 * los valores viven como variables CSS en app/globals.css y acá se exponen como clases de Tailwind.
 */
const config: Config = {
  content: ["./app/**/*.{ts,tsx}", "./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      colors: {
        primario: "var(--primario)",
        "primario-hover": "var(--primario-hover)",
        "primario-fondo": "var(--primario-fondo)",
        pared: "var(--pared)",
        "pared-2": "var(--pared-2)",
        tinta: "var(--tinta)",
        "tinta-suave": "var(--tinta-suave)",
        papel: "var(--papel)",
        borde: "var(--borde)",
        error: "var(--error)",
        "error-fondo": "var(--error-fondo)",
        ok: "var(--ok)",
        "ok-fondo": "var(--ok-fondo)",
        info: "var(--info)",
        "info-fondo": "var(--info-fondo)",
        alerta: "var(--alerta)",
        "alerta-fondo": "var(--alerta-fondo)",
        violeta: "var(--violeta)",
        "violeta-fondo": "var(--violeta-fondo)",
        rol: "var(--color-rol)",
        "texto-rol": "var(--texto-rol)",
      },
      fontFamily: {
        sans: ["var(--fuente)"],
      },
      borderRadius: {
        cc: "var(--radio)",
      },
      minHeight: {
        toque: "var(--toque)",
      },
      // Tokens de movimiento (app/globals.css): duration-corta|media|larga y ease-cc|salida.
      transitionDuration: {
        corta: "var(--dur-corta)",
        media: "var(--dur-media)",
        larga: "var(--dur-larga)",
      },
      transitionTimingFunction: {
        cc: "var(--ease)",
        salida: "var(--ease-salida)",
      },
    },
  },
};

export default config;
