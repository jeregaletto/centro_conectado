"use client";

import { useId, useState } from "react";

import { Boton } from "@/components/ui/Boton";
import { Mensaje } from "@/components/ui/Mensaje";
import { useAvisos } from "@/components/ui/Toast";
import { useAccion } from "@/features/comun/hooks";
import { api } from "@/lib/api";
import { FACULTADES, LISTA_FACULTADES } from "@/lib/facultades";
import { fechaHora } from "@/lib/fechas";
import type { FacultadAuditoria, FacultadPublicacion, UsuarioAdmin } from "@/lib/tipos";

/**
 * Las cuatro facultades de publicación de una persona, con lo que habilita cada una, y su historial.
 * Solo aparece en Gestión → Usuarios (GESTIONAR_USUARIOS); el backend valida igual quién asigna.
 */
export function FacultadesUsuario({ u, alGuardar }: { u: UsuarioAdmin; alGuardar: (u: UsuarioAdmin) => void }) {
  const id = useId();
  const avisar = useAvisos();
  const { ocupadoEn, correr } = useAccion({ motivo403: true });
  const [elegidas, setElegidas] = useState<ReadonlySet<FacultadPublicacion>>(() => new Set(u.facultades));
  const [error, setError] = useState<string | null>(null);
  const [historial, setHistorial] = useState<FacultadAuditoria[] | null>(null);

  const actuales = new Set(u.facultades);
  const sinCambios = elegidas.size === actuales.size && [...elegidas].every((f) => actuales.has(f));

  function alternar(f: FacultadPublicacion, marcada: boolean) {
    setElegidas((prev) => {
      const nuevas = new Set(prev);
      if (marcada) nuevas.add(f);
      else nuevas.delete(f);
      return nuevas;
    });
  }

  async function guardar() {
    setError(null);
    const r = await correr("guardar", () => api.admin.asignarFacultades(u.id, LISTA_FACULTADES.filter((f) => elegidas.has(f))));
    if (!r.ok) {
      setError(r.error);
      return;
    }
    alGuardar(r.valor);
    if (historial) setHistorial(null);
    avisar(`Facultades de ${u.nombre} guardadas`);
  }

  async function verHistorial() {
    if (historial) {
      setHistorial(null);
      return;
    }
    const r = await correr("historial", () => api.admin.auditoriaFacultades(u.id));
    if (r.ok) setHistorial(r.valor);
    else setError(r.error);
  }

  return (
    <form
      noValidate
      aria-label={`Facultades de ${u.nombre} ${u.apellido}`}
      className="mt-3"
      onSubmit={(e) => {
        e.preventDefault();
        void guardar();
      }}
    >
      <fieldset className="mb-3">
        <legend className="mb-1.5 font-bold">Facultades de publicación</legend>
        <p className="mb-2 text-[15px] text-tinta-suave">
          Se suman a lo que permite su rol. Cada una habilita un tipo de publicación para todo el Centro o las áreas que elija.
        </p>
        <ul className="grid gap-2">
          {LISTA_FACULTADES.map((f) => {
            const idCasilla = `${id}-${f}`;
            return (
              <li key={f} className="flex items-start gap-2.5 rounded-[10px] border-2 border-borde bg-papel px-3.5 py-2.5 has-checked:border-tinta has-checked:bg-pared">
                <input
                  id={idCasilla}
                  type="checkbox"
                  className="mt-1 size-5 shrink-0 accent-tinta"
                  checked={elegidas.has(f)}
                  onChange={(e) => alternar(f, e.target.checked)}
                  aria-describedby={`${idCasilla}-ayuda`}
                />
                <div>
                  <label htmlFor={idCasilla} className="cursor-pointer font-bold">
                    {FACULTADES[f].etiqueta}
                  </label>
                  <p id={`${idCasilla}-ayuda`} className="text-[15px] text-tinta-suave">
                    {FACULTADES[f].descripcion}
                  </p>
                </div>
              </li>
            );
          })}
        </ul>
      </fieldset>
      <Mensaje tipo="error">{error}</Mensaje>
      <div className="flex flex-wrap gap-2">
        <Boton type="submit" tamano="chico" ocupado={ocupadoEn === "guardar"} disabled={sinCambios}>
          Guardar facultades
        </Boton>
        <Boton
          type="button"
          variante="secundario"
          tamano="chico"
          ocupado={ocupadoEn === "historial"}
          onClick={() => void verHistorial()}
          aria-expanded={historial !== null}
        >
          {historial ? "Ocultar historial" : "Ver historial"}
        </Boton>
      </div>
      {historial && (
        <ul aria-label={`Historial de facultades de ${u.nombre}`} className="mt-3 grid gap-1 text-[15px]">
          {historial.length === 0 ? (
            <li className="text-tinta-suave">Nunca tuvo facultades.</li>
          ) : (
            historial.map((h) => (
              <li key={h.id}>
                <span className="font-bold">{h.accion === "ASIGNADA" ? "Asignada" : "Quitada"}</span>: {FACULTADES[h.facultad].etiqueta} · por{" "}
                {h.actor} · {fechaHora(h.fecha)}
              </li>
            ))
          )}
        </ul>
      )}
    </form>
  );
}
