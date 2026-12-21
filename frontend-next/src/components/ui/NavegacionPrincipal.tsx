"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useLayoutEffect, useRef, useState, type CSSProperties } from "react";

import { Icono } from "@/components/ui/Icono";
import { menuPara, PANTALLAS, pestanaActiva } from "@/lib/permisos";
import { useUsuario } from "@/stores/usuario";

/** Posición del ítem activo dentro de la barra, para el indicador que se desliza. */
interface Posicion {
  x: number;
  y: number;
  ancho: number;
  alto: number;
}

/**
 * Navegación principal: un solo <nav> para todos los tamaños. En el celular es una barra fija abajo; desde lg, una
 * columna fija a la izquierda. Vista completa: Inicio, Mi puesto, Agenda, Biblioteca y Equipo. Vista simple
 * (maestranza): sus 4 botones grandes. La pantalla actual se marca con aria-current="page" y, además del color,
 * con texto en negrita y una franja (no solo con color).
 *
 * La franja es un indicador único que se desliza de un ítem al otro (solo transform). Hasta que se mide (antes de
 * hidratar, o sin JS) cada ítem activo muestra su propia franja fija. En la vista simple y con reduced-motion no
 * se desliza: salta.
 */
export function NavegacionPrincipal() {
  const usuario = useUsuario();
  const pathname = usePathname();
  const activa = pestanaActiva(pathname, usuario);
  const claves = menuPara(usuario);
  const barra = useRef<HTMLElement>(null);
  const [posicion, setPosicion] = useState<Posicion | null>(null);
  // La primera ubicación no se anima: el indicador aparece en su lugar.
  const [animar, setAnimar] = useState(false);

  useLayoutEffect(() => {
    const nav = barra.current;
    if (!nav) return;
    const medir = () => {
      const item = nav.querySelector<HTMLElement>('[aria-current="page"]');
      if (!item) {
        setPosicion(null);
        return;
      }
      const n = nav.getBoundingClientRect();
      const i = item.getBoundingClientRect();
      setPosicion({ x: i.left - n.left, y: i.top - n.top, ancho: i.width, alto: i.height });
    };
    medir();
    const id = requestAnimationFrame(() => setAnimar(true));
    // La barra cambia de forma al pasar de celular a columna (lg) o al rotar la pantalla.
    const observador = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(medir);
    observador?.observe(nav);
    return () => {
      cancelAnimationFrame(id);
      observador?.disconnect();
    };
  }, [activa]);

  const estiloIndicador = posicion
    ? ({
        width: posicion.ancho,
        height: posicion.alto,
        transform: `translate(${posicion.x}px, ${posicion.y}px)`,
      } as CSSProperties)
    : undefined;

  return (
    <nav
      ref={barra}
      aria-label="Navegación principal"
      data-indicador={posicion ? "" : undefined}
      style={{ "--columnas": claves.length } as CSSProperties}
      className={
        "fixed inset-x-0 bottom-0 z-20 grid grid-cols-[repeat(var(--columnas),minmax(0,1fr))] border-t-2 border-pared-2 bg-papel pb-[env(safe-area-inset-bottom)] " +
        "lg:inset-y-0 lg:right-auto lg:w-60 lg:grid-cols-1 lg:content-start lg:gap-1 lg:border-t-0 lg:border-r-2 lg:p-3 lg:pb-3 " +
        "forced-colors:border-[CanvasText]"
      }
    >
      <p className="hidden px-3 pt-2 pb-4 text-lg font-bold text-tinta lg:block">Centro Conectado</p>
      {posicion && (
        <span
          aria-hidden="true"
          data-testid="indicador-nav"
          style={estiloIndicador}
          className={
            "pointer-events-none absolute top-0 left-0 shadow-[inset_0_4px_0_var(--color-rol)] lg:rounded-[9px] lg:bg-pared lg:shadow-[inset_4px_0_0_var(--color-rol)] " +
            (animar ? "transition-transform duration-larga ease-cc simple:transition-none" : "") +
            " forced-colors:hidden"
          }
        />
      )}
      {claves.map((clave) => {
        const p = PANTALLAS[clave];
        const esActiva = clave === activa;
        return (
          <Link
            key={clave}
            href={p.href}
            aria-current={esActiva ? "page" : undefined}
            className={
              "relative flex min-h-16 flex-col items-center justify-center gap-0.5 px-0.5 py-1.5 text-center text-[13px] text-tinta-suave no-underline transition-colors duration-corta " +
              "focus-visible:outline-offset-[-3px] simple:min-h-[76px] simple:text-base simple:font-bold " +
              "lg:min-h-12 lg:flex-row lg:justify-start lg:gap-3 lg:rounded-[9px] lg:px-3 lg:text-left lg:text-base lg:hover:bg-pared " +
              "aria-[current=page]:font-bold aria-[current=page]:text-tinta " +
              // Franja fija mientras no hay indicador medido (antes de hidratar o sin JS).
              "[nav:not([data-indicador])_&]:aria-[current=page]:shadow-[inset_0_4px_0_var(--color-rol)] " +
              "lg:[nav:not([data-indicador])_&]:aria-[current=page]:bg-pared lg:[nav:not([data-indicador])_&]:aria-[current=page]:shadow-[inset_4px_0_0_var(--color-rol)] " +
              "lg:[nav[data-indicador]_&]:aria-[current=page]:hover:bg-transparent " +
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
