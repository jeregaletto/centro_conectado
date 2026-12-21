import { redirect } from "next/navigation";
import { Suspense, ViewTransition, type ReactNode } from "react";

import { ProveedorSesion } from "@/components/ProveedorSesion";
import { Esqueleto } from "@/components/ui/Esqueleto";
import { NavegacionPrincipal } from "@/components/ui/NavegacionPrincipal";
import { usuarioActual } from "@/lib/api/servidor";

/**
 * Marco de las pantallas protegidas. La sesión se lee en el servidor (cookie → GET /api/auth/me),
 * dentro de un <Suspense> como pide Cache Components. El token no llega al navegador:
 * al cliente solo le pasamos el usuario.
 */
export default function LayoutApp({ children }: { children: ReactNode }) {
  return (
    <Suspense fallback={<Esqueleto texto="Entrando…" />}>
      <Marco>{children}</Marco>
    </Suspense>
  );
}

async function Marco({ children }: { children: ReactNode }) {
  const usuario = await usuarioActual();
  if (usuario.debeCambiarPassword) redirect("/login?cambiar=1");
  if (!usuario.areaConfirmada) redirect("/elegir-area");
  return (
    <ProveedorSesion usuario={usuario}>
      {/* Desde lg la navegación es una columna a la izquierda: el contenido se corre su ancho.
          Al cambiar de pantalla, el contenido hace un crossfade (View Transitions de React; sin soporte del navegador,
          cambia sin animar). La navegación queda afuera: no se funde, solo desliza su indicador. */}
      <ViewTransition>
        <div className="lg:pl-60">{children}</div>
      </ViewTransition>
      <NavegacionPrincipal />
    </ProveedorSesion>
  );
}
