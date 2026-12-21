import Link from "next/link";

import { Icono } from "@/components/ui/Icono";
import { ELEVACION } from "@/components/ui/Tarjeta";
import { accesosInicio, PANTALLAS, type ClavePantalla } from "@/lib/permisos";
import type { Inicio, UsuarioActual } from "@/lib/tipos";

/** Contador de pendientes de un acceso, si el backend lo manda (null = no corresponde). */
function pendientes(clave: ClavePantalla, inicio: Pick<Inicio, "pedidosPendientes" | "buzonSinResponder">): string | null {
  if (clave === "pedidos" && inicio.pedidosPendientes > 0) {
    return inicio.pedidosPendientes === 1 ? "1 pendiente" : `${inicio.pedidosPendientes} pendientes`;
  }
  if (clave === "buzon" && inicio.buzonSinResponder) {
    return inicio.buzonSinResponder === 1 ? "1 sin responder" : `${inicio.buzonSinResponder} sin responder`;
  }
  return null;
}

/**
 * Accesos de Inicio a lo que no está en la barra: Pedidos y Buzón (con su contador), Publicar y Gestión (solo para
 * quien tiene permiso, según GET /auth/me) y Mi cuenta.
 */
export function Accesos({
  usuario,
  inicio,
}: {
  usuario: Pick<UsuarioActual, "vista" | "permisos" | "publicacion">;
  inicio: Pick<Inicio, "pedidosPendientes" | "buzonSinResponder">;
}) {
  const claves = accesosInicio(usuario);
  return (
    <nav aria-label="Accesos" className="mb-5">
      <ul className="grid grid-cols-2 gap-2.5 sm:grid-cols-3">
        {claves.map((clave) => {
          const p = PANTALLAS[clave];
          const contador = pendientes(clave, inicio);
          return (
            <li key={clave}>
              <Link
                href={p.href}
                data-acceso={clave}
                className={`flex h-full min-h-24 flex-col items-start gap-1 rounded-cc bg-papel p-3.5 font-bold text-tinta no-underline simple:min-h-28 ${ELEVACION}`}
              >
                <span className="flex w-full items-center justify-between gap-2">
                  <Icono nombre={p.icono} className="size-7" />
                  {contador && (
                    <span className="rounded-full bg-primario px-2 text-sm leading-6 text-papel" data-testid={`contador-${clave}`}>
                      {contador}
                    </span>
                  )}
                </span>
                {p.etiqueta}
                {p.ayuda && <span className="text-[15px] font-normal text-tinta-suave">{p.ayuda}</span>}
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
