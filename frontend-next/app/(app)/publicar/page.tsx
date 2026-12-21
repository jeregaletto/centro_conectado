import type { Metadata } from "next";
import { redirect } from "next/navigation";

import { ErrorPantalla } from "@/components/ErrorPantalla";
import { PantallaPublicar } from "@/features/publicar/PantallaPublicar";
import { pestanasPublicar } from "@/features/publicar/pestanas";
import { cargar, usuarioActual } from "@/lib/api/servidor";
import { accedeAPublicar } from "@/lib/permisos";

export const metadata: Metadata = { title: "Publicar" };

/**
 * Requiere poder publicar algún tipo (rol + facultades) o moderar lo publicado. Sin eso: a Inicio (el backend igual
 * rechazaría con 403). Las pestañas y los tipos salen de lo que la persona puede publicar.
 */
export default async function PaginaPublicar({ searchParams }: PageProps<"/publicar">) {
  const usuario = await usuarioActual();
  if (!accedeAPublicar(usuario)) redirect("/inicio");
  const { tipo } = await searchParams;
  const sectores = await cargar((api) => api.directorio.sectores());
  if (!sectores.ok) return <ErrorPantalla titulo="Publicar" error={sectores.error} volver="/inicio" />;
  const pestanas = pestanasPublicar(usuario.publicacion);
  const inicial = pestanas.find((p) => p === tipo) ?? pestanas[0];
  return <PantallaPublicar sectores={sectores.datos} pestanaInicial={inicial} />;
}
