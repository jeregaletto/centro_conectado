import { redirect } from "next/navigation";

/** Ruta vieja: «Quién es quién» ahora es Equipo. Se mantiene para enlaces y favoritos guardados. */
export default function PaginaQuien() {
  redirect("/equipo");
}
