import { redirect } from "next/navigation";
import { Suspense, type ReactNode } from "react";

import { ProveedorSesion } from "@/components/ProveedorSesion";
import { Esqueleto } from "@/components/ui/Esqueleto";
import { usuarioActual } from "@/lib/api/servidor";

/**
 * Marco de las pantallas de la cuenta que van antes de entrar a la app (elegir el área en el primer ingreso):
 * con sesión, pero sin la barra inferior. No usa el layout de (app), que redirige acá mientras el área no
 * esté confirmada.
 */
export default function LayoutCuenta({ children }: { children: ReactNode }) {
  return (
    <Suspense fallback={<Esqueleto texto="Entrando…" />}>
      <Marco>{children}</Marco>
    </Suspense>
  );
}

async function Marco({ children }: { children: ReactNode }) {
  const usuario = await usuarioActual();
  if (usuario.debeCambiarPassword) redirect("/login?cambiar=1");
  return <ProveedorSesion usuario={usuario}>{children}</ProveedorSesion>;
}
