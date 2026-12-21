"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import type { CSSProperties } from "react";

import { Icono } from "@/components/ui/Icono";
import { menuPara, PANTALLAS, pestanaActiva } from "@/lib/permisos";
import { useUsuario } from "@/stores/usuario";

/**
 * Navegación principal: un solo <nav> para todos los tamaños. En el celular es una barra fija abajo; desde lg, una
 * columna fija a la izquierda. Vista completa: Inicio, Mi puesto, Agenda, Biblioteca y Equipo. Vista simple
 * (maestranza): sus 4 botones grandes. La pantalla actual se marca con aria-current="page" y, además del color,
 * con texto en negrita y una franja (no solo con color).
 */
export function NavegacionPrincipal() {
  const usuario = useUsuario();
  const pathname = usePathname();
  const activa = pestanaActiva(pathname, usuario);
  const claves = menuPara(usuario);

  return (
    <nav
      aria-label="Navegación principal"
      style={{ "--columnas": claves.length } as CSSProperties}
      className={
        "fixed inset-x-0 bottom-0 z-20 grid grid-cols-[repeat(var(--columnas),minmax(0,1fr))] border-t-2 border-pared-2 bg-papel pb-[env(safe-area-inset-bottom)] " +
        "lg:inset-y-0 lg:right-auto lg:w-60 lg:grid-cols-1 lg:content-start lg:gap-1 lg:border-t-0 lg:border-r-2 lg:p-3 lg:pb-3 " +
        "forced-colors:border-[CanvasText]"
      }
    >
      <p className="hidden px-3 pt-2 pb-4 text-lg font-bold text-tinta lg:block">Centro Conectado</p>
      {claves.map((clave) => {
        const p = PANTALLAS[clave];
        const esActiva = clave === activa;
        return (
          <Link
            key={clave}
            href={p.href}
            aria-current={esActiva ? "page" : undefined}
            className={
              "flex min-h-16 flex-col items-center justify-center gap-0.5 px-0.5 py-1.5 text-center text-[13px] text-tinta-suave no-underline " +
              "focus-visible:outline-offset-[-3px] simple:min-h-[76px] simple:text-base simple:font-bold " +
              "lg:min-h-12 lg:flex-row lg:justify-start lg:gap-3 lg:rounded-[9px] lg:px-3 lg:text-left lg:text-base lg:hover:bg-pared " +
              "aria-[current=page]:font-bold aria-[current=page]:text-tinta aria-[current=page]:shadow-[inset_0_4px_0_var(--color-rol)] " +
              "lg:aria-[current=page]:bg-pared lg:aria-[current=page]:shadow-[inset_4px_0_0_var(--color-rol)] " +
              "forced-colors:aria-[current=page]:underline"
            }
          >
            <Icono nombre={p.icono} className="size-6 shrink-0 simple:size-8" />
            <span>{p.etiqueta}</span>
          </Link>
        );
      })}
    </nav>
  );
}
