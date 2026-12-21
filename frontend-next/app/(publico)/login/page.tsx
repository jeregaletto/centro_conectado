import type { Metadata } from "next";
import { Suspense } from "react";

import { Esqueleto } from "@/components/ui/Esqueleto";
import { datosDemo } from "@/features/login/credencialesDemo";
import { PantallaLogin } from "@/features/login/PantallaLogin";
import { rutaSegura } from "@/lib/rutas";

export const metadata: Metadata = { title: "Ingresar" };

export default function PaginaLogin({ searchParams }: PageProps<"/login">) {
  return (
    <Suspense fallback={<Esqueleto />}>
      <Login searchParams={searchParams} />
    </Suspense>
  );
}

async function Login({ searchParams }: { searchParams: PageProps<"/login">["searchParams"] }) {
  const p = await searchParams;
  const uno = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);
  return (
    <PantallaLogin
      volver={rutaSegura(uno(p.volver))}
      vencida={uno(p.vencida) === "1"}
      cambiar={uno(p.cambiar) === "1"}
      demo={datosDemo()}
    />
  );
}
