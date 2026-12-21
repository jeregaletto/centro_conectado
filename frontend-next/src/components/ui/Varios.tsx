"use client";

import { useId, useLayoutEffect, useRef, type HTMLAttributes, type ReactNode } from "react";

import { despuesDeAnimar } from "@/lib/movimiento";
import type { Avance } from "@/lib/tipos";

export function Seccion({ titulo, children, id }: { titulo: ReactNode; children: ReactNode; id?: string }) {
  return (
    <section aria-labelledby={id} className="mb-2">
      <h2 id={id} className="mt-6 mb-2.5 text-[19px] font-bold first:mt-1 simple:text-[22px]">
        {titulo}
      </h2>
      {children}
    </section>
  );
}

interface PropsPestanas<T extends string> {
  etiqueta: string;
  opciones: readonly { valor: T; texto: string }[];
  activa: T;
  alCambiar: (valor: T) => void;
  /** id del panel que controlan las pestañas. */
  panel?: string;
}

/** Pestañas accesibles (tablist). Flechas izquierda/derecha para moverse. */
export function Pestanas<T extends string>({ etiqueta, opciones, activa, alCambiar, panel }: PropsPestanas<T>) {
  const base = useId();
  return (
    <div
      role="tablist"
      aria-label={etiqueta}
      className="mb-3.5 flex gap-1.5 overflow-x-auto rounded-cc bg-pared-2 p-1"
      onKeyDown={(e) => {
        const i = opciones.findIndex((o) => o.valor === activa);
        if (e.key === "ArrowRight") alCambiar(opciones[(i + 1) % opciones.length].valor);
        if (e.key === "ArrowLeft") alCambiar(opciones[(i - 1 + opciones.length) % opciones.length].valor);
      }}
    >
      {opciones.map((o) => (
        <button
          key={o.valor}
          id={`${base}-${o.valor}`}
          type="button"
          role="tab"
          aria-selected={o.valor === activa}
          aria-controls={panel}
          tabIndex={o.valor === activa ? 0 : -1}
          onClick={() => alCambiar(o.valor)}
          className={
            "min-h-11 flex-1 cursor-pointer rounded-[9px] px-3 font-bold whitespace-nowrap text-tinta-suave transition-[color,background-color,box-shadow] duration-corta ease-cc simple:min-h-14 " +
            "aria-selected:bg-papel aria-selected:text-tinta aria-selected:shadow-[0_1px_0_var(--borde)]"
          }
        >
          {o.texto}
        </button>
      ))}
    </div>
  );
}

interface PropsPanelAnimado extends HTMLAttributes<HTMLDivElement> {
  /** Lo que identifica al contenido (por ejemplo, la pestaña activa): cuando cambia, el panel anima su alto. */
  clave: string;
  children: ReactNode;
}

/**
 * Panel de pestañas que cambia de alto con transición (de la altura anterior a la nueva) y cuyo contenido nuevo entra
 * con fade. Solo anima cuando cambia `clave`: si el contenido crece por otra razón (resultados de una búsqueda), el
 * alto sigue siendo automático. Durante la animación recorta lo que sobra; después vuelve a height: auto.
 */
export function PanelAnimado({ clave, children, ...resto }: PropsPanelAnimado) {
  const panel = useRef<HTMLDivElement>(null);
  const altoAnterior = useRef<number | null>(null);

  // El alto del panel mientras no cambia la clave: es el punto de partida de la próxima animación.
  useLayoutEffect(() => {
    const el = panel.current;
    if (!el || typeof ResizeObserver === "undefined") return;
    const observador = new ResizeObserver(() => {
      if (!el.style.height) altoAnterior.current = el.getBoundingClientRect().height;
    });
    observador.observe(el);
    return () => observador.disconnect();
  }, []);

  useLayoutEffect(() => {
    const el = panel.current;
    const desde = altoAnterior.current;
    if (!el) return;
    const hasta = el.getBoundingClientRect().height;
    altoAnterior.current = hasta;
    if (desde === null || Math.abs(desde - hasta) < 1) return;
    el.style.overflow = "clip";
    el.style.height = `${desde}px`;
    el.getBoundingClientRect(); // aplica el alto de partida antes de pasar al nuevo
    el.style.height = `${hasta}px`;
    despuesDeAnimar(el, () => {
      el.style.height = "";
      el.style.overflow = "";
    });
  }, [clave]);

  return (
    <div ref={panel} className="transition-[height] duration-larga ease-cc" {...resto}>
      <div key={clave} className="entrada">
        {children}
      </div>
    </div>
  );
}

export function BarraAvance({ avance, etiqueta }: { avance: Avance; etiqueta: string }) {
  return (
    <div
      role="progressbar"
      aria-label={etiqueta}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={avance.porcentaje}
      className="h-4 overflow-hidden rounded-full bg-pared-2"
    >
      {/* Se llena con transform (no width): sin recalcular el layout en cada cambio. */}
      <div
        data-testid="barra-avance"
        className="h-full origin-left bg-ok transition-transform duration-larga ease-cc"
        style={{ transform: `scaleX(${Math.min(100, Math.max(0, avance.porcentaje)) / 100})` }}
      />
    </div>
  );
}

export function Plegable({
  titulo,
  abierto,
  alCambiar,
  children,
}: {
  titulo: ReactNode;
  abierto?: boolean;
  alCambiar?: (abierto: boolean) => void;
  children: ReactNode;
}) {
  return (
    <details
      open={abierto}
      onToggle={(e) => alCambiar?.(e.currentTarget.open)}
      className="plegable group mb-4 rounded-cc bg-papel"
    >
      <summary className="flex min-h-toque cursor-pointer list-none items-center justify-between px-4 py-3.5 font-bold [&::-webkit-details-marker]:hidden">
        {titulo}
        {/* El + gira y queda como ×: avisa que se abre o se cierra, sin cambiar de texto. */}
        <span aria-hidden="true" className="text-2xl leading-none transition-transform duration-media ease-cc group-open:rotate-45">
          +
        </span>
      </summary>
      <div className="px-4 pb-4">{children}</div>
    </details>
  );
}

export function Formulario({
  children,
  alEnviar,
  etiqueta,
  className = "",
}: {
  children: ReactNode;
  alEnviar: (datos: FormData, form: HTMLFormElement) => void;
  etiqueta?: string;
  className?: string;
}) {
  return (
    <form
      noValidate
      aria-label={etiqueta}
      className={`mb-4 rounded-cc bg-papel p-4 ${className}`}
      onSubmit={(e) => {
        e.preventDefault();
        alEnviar(new FormData(e.currentTarget), e.currentTarget);
      }}
    >
      {children}
    </form>
  );
}
