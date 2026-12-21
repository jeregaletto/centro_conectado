import type { Metadata, Viewport } from "next";
import { Figtree } from "next/font/google";

import "./globals.css";

// Figtree (variable, de 300 a 900): next/font la descarga al compilar y la sirve desde la app (self-hosted).
const figtree = Figtree({
  subsets: ["latin"],
  variable: "--fuente-figtree",
  display: "swap",
});

export const metadata: Metadata = {
  title: { default: "Centro Conectado", template: "%s · Centro Conectado" },
  description: "Comunicación interna del Centro: avisos, agenda, pedidos y buzón.",
};

export const viewport: Viewport = {
  // Metadata no lee variables CSS: es el mismo bordó que --primario en app/globals.css.
  themeColor: "#A8152E",
  width: "device-width",
  initialScale: 1,
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="es-AR" className={figtree.variable}>
      <body className="min-h-dvh antialiased">{children}</body>
    </html>
  );
}
