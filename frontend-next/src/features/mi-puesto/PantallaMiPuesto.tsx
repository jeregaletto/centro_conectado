"use client";

import { useState } from "react";

import { DatosContacto } from "@/components/Contacto";
import { Contenido, Encabezado } from "@/components/ui/Encabezado";
import { Icono } from "@/components/ui/Icono";
import { Mensaje, Vacio } from "@/components/ui/Mensaje";
import { Chip, Tarjeta } from "@/components/ui/Tarjeta";
import { BarraAvance, Seccion } from "@/components/ui/Varios";
import { rutaPdf } from "@/features/biblioteca/enlaces";
import { useAccion } from "@/features/comun/hooks";
import { api } from "@/lib/api";
import { fechaLarga, hora } from "@/lib/fechas";
import { esNombreIcono } from "@/lib/iconos";
import { tiene } from "@/lib/permisos";
import type { MiPuesto, Sector, TareaDelDia } from "@/lib/tipos";
import { useUsuario } from "@/stores/usuario";
import { SelectorOtraArea, VistaAreaAjena, type Desbloqueos } from "./OtraArea";

function textoAvance(mp: MiPuesto): string {
  const a = mp.avance;
  if (a.total === 0) return "No tenés tareas asignadas";
  return a.hechas === a.total ? `¡Listo! Hiciste las ${a.total} tareas` : `Hiciste ${a.hechas} de ${a.total}`;
}

interface Props {
  inicial: MiPuesto;
  /** Áreas del Centro, para "Ver otra área". */
  sectores: Sector[];
  /** Solo en modo demo (MODO_DEMO=true): el código de acceso, como pista. */
  pistaCodigo: string | null;
}

export function PantallaMiPuesto({ inicial, sectores, pistaCodigo }: Props) {
  const usuario = useUsuario();
  const [mp, setMp] = useState(inicial);
  const [error, setError] = useState<string | null>(null);
  const { ocupadoEn, correr } = useAccion();
  // Ver otra área: solo lectura, sin cambiar la propia. Maestranza (vista simple) no lo ve.
  const conOtraArea = usuario.vista !== "SIMPLE" && sectores.length > 1;
  const [ajena, setAjena] = useState<Sector | null>(null);
  const [desbloqueos, setDesbloqueos] = useState<Desbloqueos>(new Map());

  function olvidar(id: number) {
    setDesbloqueos((previos) => {
      const nuevos = new Map(previos);
      nuevos.delete(id);
      return nuevos;
    });
  }

  async function alternar(t: TareaDelDia) {
    if (ocupadoEn) return;
    setError(null);
    // Tildar = POST, destildar = DELETE. Las dos devuelven la pantalla completa: repintamos con eso.
    const r = await correr(`t-${t.id}`, () => (t.completada ? api.puesto.desmarcar(t.id) : api.puesto.completar(t.id)));
    if (r.ok) setMp(r.valor);
    else setError(r.error);
  }

  return (
    <>
      <Encabezado
        titulo="Mi puesto"
        subtitulo={[mp.puesto, mp.sector, fechaLarga(mp.fecha)].filter(Boolean).join(" · ")}
      />
      <Contenido>
        {!ajena && (
          <>
            <section aria-live="polite" className="mb-3.5 rounded-cc bg-papel p-4">
              <p className="mb-2 text-xl font-bold" data-testid="avance-texto">
                {textoAvance(mp)}
              </p>
              <BarraAvance avance={mp.avance} etiqueta="Avance de tus tareas" />
            </section>
            <Mensaje tipo="error">{error}</Mensaje>
          </>
        )}
        <p className="mb-3.5 flex flex-wrap items-center gap-x-2 text-[15px] text-tinta-suave">
          <span>Tu área: {mp.sector}</span>
          {/* Sin enlace a Cambiar de área: Mi puesto solo se ve con el área confirmada (la primera elección la fuerza
              el layout). El cambio sigue en /elegir-area y lo controla el backend: exige el código del área nueva. */}
          <span>Para cambiar de área, pedíselo a tu referente.</span>
        </p>
        {conOtraArea && (
          <SelectorOtraArea sectores={sectores} propia={usuario.sector.id} valor={ajena?.id ?? null} alElegir={setAjena} />
        )}

        {ajena ? (
          <VistaAreaAjena
            key={ajena.id}
            area={ajena}
            general={tiene(usuario, "GESTIONAR_TAREAS_GENERAL")}
            expira={desbloqueos.get(ajena.id) ?? null}
            pistaCodigo={pistaCodigo}
            alDesbloquear={(d) => setDesbloqueos((previos) => new Map(previos).set(d.sectorId, Date.parse(d.expiraEn)))}
            alPerderAcceso={() => olvidar(ajena.id)}
            alVolver={() => setAjena(null)}
          />
        ) : (
          <>

          <Seccion titulo="Tareas de hoy" id="t-tareas">
            {mp.tareas.length === 0 ? (
              <Vacio>Tu sector todavía no cargó tareas para tu puesto. Consultá a tu referente.</Vacio>
            ) : (
              <ul className="escalonada">
                {mp.tareas.map((t) => (
                  <li key={t.id}>
                    <button
                      type="button"
                      aria-pressed={t.completada}
                      aria-busy={ocupadoEn === `t-${t.id}` || undefined}
                      disabled={ocupadoEn !== null}
                      onClick={() => alternar(t)}
                      className={
                        "mb-2.5 grid min-h-[72px] w-full cursor-pointer grid-cols-[auto_1fr_auto] items-center gap-3.5 rounded-cc border-[3px] px-4 py-3 text-left simple:min-h-[92px] disabled:cursor-wait " +
                        (t.completada ? "border-ok bg-ok-fondo" : "border-pared-2 bg-papel")
                      }
                    >
                      <Icono nombre={esNombreIcono(t.icono) ? t.icono : "check"} className="size-9 simple:size-11" />
                      <span>
                        <span className={`block font-bold ${t.completada ? "line-through" : ""}`}>{t.titulo}</span>
                        {t.descripcion && <span className="block text-[15px] text-tinta-suave">{t.descripcion}</span>}
                        {t.frecuencia === "SEMANAL" && <Chip>Esta semana</Chip>}
                        {t.completada && t.completadaEn && (
                          <span className="block text-[15px] text-tinta-suave">Hecha a las {hora(t.completadaEn)}</span>
                        )}
                      </span>
                      <span
                        aria-hidden="true"
                        className={`grid size-10 place-items-center rounded-full border-[3px] transition-colors duration-media ease-cc ${t.completada ? "border-ok bg-ok text-papel" : "border-borde"}`}
                      >
                        {t.completada && (
                          <svg viewBox="0 0 24 24" className="check-animado size-6" fill="none" stroke="currentColor" strokeWidth={3}>
                            <path strokeLinecap="round" strokeLinejoin="round" d="m6 12 4 4 8-8" />
                          </svg>
                        )}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </Seccion>

          {mp.referente && (
            <Seccion titulo="¿Dudas? Tu referente" id="t-referente">
              <Tarjeta>
                <DatosContacto contacto={mp.referente} whatsapp={false} />
              </Tarjeta>
            </Seccion>
          )}

          {mp.protocolos.length > 0 && (
            <Seccion titulo="Protocolos de tu sector" id="t-protocolos">
              {mp.protocolos.map((p) => (
                <a
                  key={p.id}
                  href={p.tienePdf ? rutaPdf(p.id) : p.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="mb-2.5 flex items-center gap-2 rounded-cc border-l-[6px] border-l-pared-2 bg-papel px-4 py-3.5 font-bold text-tinta no-underline"
                >
                  <Icono nombre="documento" /> {p.titulo}
                </a>
              ))}
            </Seccion>
          )}
          </>
        )}
      </Contenido>
    </>
  );
}
