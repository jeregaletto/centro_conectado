"use client";

import type { CSSProperties } from "react";

import { FACULTADES } from "@/lib/facultades";
import { COLOR_ROL } from "@/lib/permisos";
import type { UsuarioDemo } from "./demo";

interface Props {
  usuarios: readonly UsuarioDemo[];
  /** Completa usuario y contraseña de demo y envía el formulario. */
  alElegir: (usuario: string) => void;
  ocupado?: boolean;
}

/** Tarjetas para entrar como un usuario de prueba. Solo se muestra en modo demo (MODO_DEMO=true). */
export function SelectorDemo({ usuarios, alElegir, ocupado = false }: Props) {
  return (
    <section aria-labelledby="titulo-demo" className="mt-10">
      <p className="mb-2 inline-block rounded-full bg-primario px-3 py-0.5 text-sm font-bold text-papel">Modo demo</p>
      <h2 id="titulo-demo" className="mb-1 text-[17px] font-bold">
        Entrar con un usuario de prueba
      </h2>
      <p className="mb-3.5 text-[15px] text-tinta-suave">
        Personas y datos ficticios. Elegí una tarjeta: se completan el usuario y la contraseña de demostración y
        entrás con un clic.
      </p>
      <ul className="grid gap-2.5">
        {usuarios.map((d) => (
          <li key={d.usuario}>
            <button
              type="button"
              disabled={ocupado}
              onClick={() => alElegir(d.usuario)}
              style={{ "--c": COLOR_ROL[d.rol] } as CSSProperties}
              className={
                "grid w-full cursor-pointer grid-cols-[1fr_auto] items-center gap-3 rounded-[12px] border-2 border-borde " +
                "border-l-8 border-l-(--c) bg-papel px-4 py-3 text-left hover:border-tinta disabled:cursor-wait disabled:opacity-60"
              }
            >
              <span>
                <span className="block leading-tight font-bold">
                  {d.nombre} {d.apellido}
                </span>
                <span className="block text-[15px]">
                  {d.etiqueta} · {d.puesto}
                </span>
                <span className="block text-[15px] text-tinta-suave">{d.sector}</span>
                {d.facultades.length > 0 && (
                  <span className="mt-1 flex flex-wrap gap-1">
                    {d.facultades.map((f) => (
                      <span key={f} className="rounded-full bg-pared px-2 py-0.5 text-sm font-bold">
                        {FACULTADES[f].etiqueta}
                      </span>
                    ))}
                  </span>
                )}
              </span>
              <span className="text-[15px] font-bold">Entrar</span>
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}
