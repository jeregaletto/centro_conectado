"use client";

import { useCallback, useEffect, useRef, useState, type KeyboardEvent, type PointerEvent } from "react";

import { Boton } from "@/components/ui/Boton";
import { Meta } from "@/components/ui/Tarjeta";

import { ALT_ORGANIGRAMA, ETIQUETA_ESTADO, ORGANIGRAMA, type EstadoArea, type NodoOrganigrama } from "./estructura";

export const ESCALA_MIN = 1;
export const ESCALA_MAX = 4;
const PASO_BOTON = 1.25;
const PASO_TECLA = 48;

interface Vista {
  escala: number;
  x: number;
  y: number;
}

const INICIAL: Vista = { escala: 1, x: 0, y: 0 };

function limitar(v: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, v));
}

/**
 * Visor del organigrama con zoom y desplazamiento, sin librerías: Pointer Events (un dedo o el mouse arrastran, dos
 * dedos pellizcan), la rueda acerca y aleja sobre el punto del cursor, y los botones y el teclado hacen lo mismo.
 * A escala 1 se ve la imagen completa; nunca se puede perder de vista.
 */
export function VisorOrganigrama({ src = "/organigrama.svg" }: { src?: string }) {
  const marco = useRef<HTMLDivElement>(null);
  const punteros = useRef(new Map<number, { x: number; y: number }>());
  const [vista, setVista] = useState<Vista>(INICIAL);

  /** Mantiene la imagen dentro del marco: a escala e, el desplazamiento va de (ancho - ancho·e) a 0. */
  const acomodar = useCallback((v: Vista): Vista => {
    const el = marco.current;
    const escala = limitar(v.escala, ESCALA_MIN, ESCALA_MAX);
    if (!el) return { escala, x: 0, y: 0 };
    const { width, height } = el.getBoundingClientRect();
    return {
      escala,
      x: limitar(v.x, width - width * escala, 0),
      y: limitar(v.y, height - height * escala, 0),
    };
  }, []);

  /** Cambia la escala dejando quieto el punto (px, py) del marco. Sin punto, el centro. */
  const zoom = useCallback(
    (factor: number, px?: number, py?: number) => {
      setVista((v) => {
        const el = marco.current;
        const r = el?.getBoundingClientRect();
        const cx = px ?? (r ? r.width / 2 : 0);
        const cy = py ?? (r ? r.height / 2 : 0);
        const escala = limitar(v.escala * factor, ESCALA_MIN, ESCALA_MAX);
        const k = escala / v.escala;
        return acomodar({ escala, x: cx - (cx - v.x) * k, y: cy - (cy - v.y) * k });
      });
    },
    [acomodar],
  );

  // La rueda se escucha a mano: React registra "wheel" como pasivo y no deja cancelar el scroll de la página.
  useEffect(() => {
    const el = marco.current;
    if (!el) return;
    const alGirar = (e: WheelEvent) => {
      e.preventDefault();
      const r = el.getBoundingClientRect();
      zoom(e.deltaY < 0 ? 1.15 : 1 / 1.15, e.clientX - r.left, e.clientY - r.top);
    };
    el.addEventListener("wheel", alGirar, { passive: false });
    return () => el.removeEventListener("wheel", alGirar);
  }, [zoom]);

  function alBajar(e: PointerEvent<HTMLDivElement>) {
    e.currentTarget.setPointerCapture?.(e.pointerId);
    punteros.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
  }

  function alMover(e: PointerEvent<HTMLDivElement>) {
    const p = punteros.current;
    const antes = p.get(e.pointerId);
    if (!antes) return;
    const ahora = { x: e.clientX, y: e.clientY };
    if (p.size === 1) {
      setVista((v) => acomodar({ ...v, x: v.x + ahora.x - antes.x, y: v.y + ahora.y - antes.y }));
    } else if (p.size === 2) {
      const otro = [...p.entries()].find(([id]) => id !== e.pointerId)?.[1];
      if (otro) {
        const distAntes = Math.hypot(antes.x - otro.x, antes.y - otro.y);
        const distAhora = Math.hypot(ahora.x - otro.x, ahora.y - otro.y);
        const r = e.currentTarget.getBoundingClientRect();
        if (distAntes > 0) zoom(distAhora / distAntes, (ahora.x + otro.x) / 2 - r.left, (ahora.y + otro.y) / 2 - r.top);
      }
    }
    p.set(e.pointerId, ahora);
  }

  function alSoltar(e: PointerEvent<HTMLDivElement>) {
    punteros.current.delete(e.pointerId);
  }

  function alTeclear(e: KeyboardEvent<HTMLDivElement>) {
    const mover = (dx: number, dy: number) => setVista((v) => acomodar({ ...v, x: v.x + dx, y: v.y + dy }));
    const acciones: Record<string, () => void> = {
      ArrowLeft: () => mover(PASO_TECLA, 0),
      ArrowRight: () => mover(-PASO_TECLA, 0),
      ArrowUp: () => mover(0, PASO_TECLA),
      ArrowDown: () => mover(0, -PASO_TECLA),
      "+": () => zoom(PASO_BOTON),
      "=": () => zoom(PASO_BOTON),
      "-": () => zoom(1 / PASO_BOTON),
      "0": () => setVista(INICIAL),
    };
    const accion = acciones[e.key];
    if (accion) {
      e.preventDefault();
      accion();
    }
  }

  const porcentaje = Math.round(vista.escala * 100);
  return (
    <figure className="mb-4">
      <div className="mb-2 flex flex-wrap items-center gap-2">
        <Boton variante="secundario" tamano="chico" onClick={() => zoom(PASO_BOTON)} disabled={vista.escala >= ESCALA_MAX}>
          <span aria-hidden="true">+</span> Acercar
        </Boton>
        <Boton variante="secundario" tamano="chico" onClick={() => zoom(1 / PASO_BOTON)} disabled={vista.escala <= ESCALA_MIN}>
          <span aria-hidden="true">−</span> Alejar
        </Boton>
        <Boton variante="secundario" tamano="chico" onClick={() => setVista(INICIAL)} disabled={vista.escala === 1}>
          Ver completo
        </Boton>
        <span aria-live="polite" data-testid="zoom-organigrama" className="text-[15px] text-tinta-suave">
          Zoom {porcentaje} %
        </span>
      </div>
      <div
        ref={marco}
        tabIndex={0}
        role="group"
        aria-label="Organigrama: arrastrá para moverte; con las flechas, más y menos también"
        aria-roledescription="visor con zoom"
        onPointerDown={alBajar}
        onPointerMove={alMover}
        onPointerUp={alSoltar}
        onPointerCancel={alSoltar}
        onKeyDown={alTeclear}
        className="relative aspect-[5/4] w-full cursor-grab touch-none overflow-hidden rounded-cc border-2 border-pared-2 bg-papel select-none active:cursor-grabbing"
      >
        {/* eslint-disable-next-line @next/next/no-img-element -- SVG estático: next/image no aporta nada y lo rasteriza */}
        <img
          src={src}
          alt={ALT_ORGANIGRAMA}
          width={1000}
          height={800}
          draggable={false}
          data-testid="imagen-organigrama"
          style={{ transform: `translate(${vista.x}px, ${vista.y}px) scale(${vista.escala})` }}
          className="pointer-events-none block h-auto w-full origin-top-left"
        />
      </div>
      <figcaption>
        <Meta>Arrastrá para moverte. Pellizcá, usá la rueda o los botones para acercar.</Meta>
      </figcaption>
    </figure>
  );
}

// Los mismos tonos que public/organigrama.svg (que, por ser una imagen, no puede leer las variables CSS).
const MARCA_ESTADO: Record<EstadoArea, string> = {
  CONFIRMADO: "border-primario bg-primario-fondo",
  A_CONFIRMAR: "border-dashed border-primario bg-papel",
  EXTERNO: "border-borde bg-pared-2",
};

function Nodo({ nodo }: { nodo: NodoOrganigrama }) {
  return (
    <li className="mt-1.5">
      <span className="inline-flex flex-wrap items-baseline gap-x-2">
        <span aria-hidden="true" className={`inline-block size-3 shrink-0 rounded-sm border-2 ${MARCA_ESTADO[nodo.estado]}`} />
        <strong>{nodo.nombre}</strong>
        {nodo.detalle && <span>· {nodo.detalle}</span>}
        <span className="text-[15px] text-tinta-suave">({ETIQUETA_ESTADO[nodo.estado]})</span>
      </span>
      {nodo.hijos && (
        <ul className="ml-2 border-l-2 border-pared-2 pl-4">
          {nodo.hijos.map((h) => (
            <Nodo key={h.nombre} nodo={h} />
          ))}
        </ul>
      )}
    </li>
  );
}

/** La misma estructura en texto, para lectores de pantalla y para quien prefiere leerla. */
export function EstructuraEnTexto() {
  return (
    <section aria-labelledby="t-estructura" className="rounded-cc bg-papel p-4">
      <h2 id="t-estructura" className="mb-1 text-[19px] font-bold">
        La estructura en texto
      </h2>
      <ul data-testid="estructura-organigrama">
        <Nodo nodo={ORGANIGRAMA} />
      </ul>
    </section>
  );
}
