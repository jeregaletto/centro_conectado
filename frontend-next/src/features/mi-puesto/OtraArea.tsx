"use client";

import { useEffect, useState } from "react";

import { Boton } from "@/components/ui/Boton";
import { Campo, claseEntrada } from "@/components/ui/Campo";
import { Icono } from "@/components/ui/Icono";
import { Mensaje, Vacio } from "@/components/ui/Mensaje";
import { Chip, Meta, Tarjeta, TituloTarjeta } from "@/components/ui/Tarjeta";
import { BarraAvance, Seccion } from "@/components/ui/Varios";
import { Esqueleto } from "@/components/ui/Esqueleto";
import { ModalCodigoArea } from "@/features/gestion/ModalCodigoArea";
import { api } from "@/lib/api";
import { esApiError, mensajeAmigable } from "@/lib/api/errores";
import { esNombreIcono } from "@/lib/iconos";
import type { AreaDesbloqueada, AvanceUsuario, Sector, TareaPuesto } from "@/lib/tipos";

/** Cada cuánto se recalcula el vencimiento del desbloqueo (minutos del cartel y pedido del código al vencer). */
export const INTERVALO_RELOJ_MS = 15_000;

/** Áreas desbloqueadas en esta pantalla: id del área → vencimiento (ms). Solo para la vista: decide el backend. */
export type Desbloqueos = ReadonlyMap<number, number>;

/**
 * Selector "Ver otra área": distinto de "Cambiar de área" (que cambia el área de la persona). Ver otra área es
 * solo lectura y no cambia nada.
 */
export function SelectorOtraArea({
  sectores,
  propia,
  valor,
  alElegir,
}: {
  sectores: Sector[];
  propia: number;
  valor: number | null;
  alElegir: (area: Sector | null) => void;
}) {
  return (
    <Campo nombre="ver-otra-area" etiqueta="Ver otra área" ayuda="Sus tareas y su avance, en solo lectura. No cambia tu área.">
      {(p) => (
        <select
          {...p}
          value={valor ?? ""}
          onChange={(e) => alElegir(sectores.find((s) => s.id === Number(e.target.value)) ?? null)}
          className={claseEntrada}
        >
          <option value="">Mi área</option>
          {sectores
            .filter((s) => s.id !== propia)
            .map((s) => (
              <option key={s.id} value={s.id}>
                {s.nombre}
              </option>
            ))}
        </select>
      )}
    </Campo>
  );
}

/** La hora, recalculada cada `cadaMs`. `refrescar` la pone al día ya (por ejemplo, al desbloquear). */
function useAhora(cadaMs: number): [number, () => void] {
  const [ahora, setAhora] = useState(() => Date.now());
  useEffect(() => {
    const t = setInterval(() => setAhora(Date.now()), cadaMs);
    return () => clearInterval(t);
  }, [cadaMs]);
  return [ahora, () => setAhora(Date.now())];
}

interface Datos {
  clave: string;
  tareas: TareaPuesto[];
  avance: AvanceUsuario[];
}

interface PropsVista {
  area: Sector;
  /** Dirección y Calidad: ven cualquier área sin código. */
  general: boolean;
  /** Vencimiento del desbloqueo de esta área (ms), o null si no hay. */
  expira: number | null;
  /** Solo en modo demo: el código, para que quien prueba no quede trabado. */
  pistaCodigo: string | null;
  alDesbloquear: (d: AreaDesbloqueada) => void;
  /** El desbloqueo venció o el backend lo rechazó (403). */
  alPerderAcceso: () => void;
  alVolver: () => void;
}

/**
 * Tareas y avance de un área ajena, en solo lectura. Sin desbloqueo vigente no se pide ni se muestra nada del área:
 * solo el aviso y el cuadro del código. Si vence (reloj) o el backend responde 403, vuelve a pedir el código.
 */
export function VistaAreaAjena({ area, general, expira, pistaCodigo, alDesbloquear, alPerderAcceso, alVolver }: PropsVista) {
  const [ahora, refrescarAhora] = useAhora(INTERVALO_RELOJ_MS);
  const vigente = general || (expira !== null && expira > ahora);
  const [cerroElCuadro, setCerroElCuadro] = useState(false);
  const [aviso, setAviso] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [datos, setDatos] = useState<Datos | null>(null);
  const clave = `${area.id}|${expira ?? "general"}`;

  useEffect(() => {
    if (!vigente) return;
    let actual = true;
    Promise.all([api.puesto.tareasSector(area.id), api.puesto.avanceSector(area.id)])
      .then(([tareas, avance]) => {
        if (actual) setDatos({ clave, tareas, avance: avance.filter((a) => a.avance.total > 0) });
      })
      .catch((e: unknown) => {
        if (!actual) return;
        if (esApiError(e) && e.status === 403 && !general) {
          setAviso("Tu acceso a esta área venció. Ingresá el código de nuevo.");
          setCerroElCuadro(false);
          alPerderAcceso();
          return;
        }
        setError(mensajeAmigable(e));
      });
    return () => {
      actual = false;
    };
    // alPerderAcceso cambia en cada render del padre: no tiene que volver a pedir los datos.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [area.id, clave, vigente, general]);

  const minutos = expira !== null ? Math.max(1, Math.ceil((expira - ahora) / 60_000)) : null;
  const visibles = vigente && datos?.clave === clave ? datos : null;

  if (!vigente) {
    return (
      <>
        <Mensaje tipo="info">{aviso}</Mensaje>
        <section aria-labelledby="titulo-bloqueada" className="mb-3.5 rounded-cc border-2 border-dashed border-borde bg-papel p-4">
          <h2 id="titulo-bloqueada" className="mb-1 text-[19px] font-bold">
            Esta área requiere código de acceso
          </h2>
          <p className="mb-3 text-tinta-suave">
            Para ver las tareas y el avance de {area.nombre}, en solo lectura, ingresá el código de acceso.
          </p>
          {pistaCodigo && (
            <p className="mb-3 rounded-[10px] bg-alerta-fondo px-3 py-2 text-alerta">
              <strong>Es una demo:</strong> el código es <strong>{pistaCodigo}</strong>.
            </p>
          )}
          <div className="flex flex-wrap gap-2.5">
            <Boton onClick={() => setCerroElCuadro(false)}>Ingresar código</Boton>
            <Boton variante="secundario" onClick={alVolver}>
              Volver a mi área
            </Boton>
          </div>
        </section>
        {!cerroElCuadro && (
          <ModalCodigoArea
            area={area}
            alCerrar={() => setCerroElCuadro(true)}
            alDesbloquear={(d) => {
              setAviso(null);
              setError(null);
              refrescarAhora();
              alDesbloquear(d);
            }}
          />
        )}
      </>
    );
  }

  return (
    <>
      <div
        role="status"
        aria-live="polite"
        className="mb-3.5 flex flex-wrap items-center justify-between gap-2.5 rounded-[10px] border-l-[6px] border-info bg-info-fondo px-3.5 py-3 text-info"
      >
        <p className="font-bold">
          Viendo {area.nombre} (solo lectura){minutos !== null && ` · vence en ${minutos} min`}
        </p>
        <Boton variante="secundario" tamano="chico" onClick={alVolver}>
          Volver a mi área
        </Boton>
      </div>
      <Mensaje tipo="error">{error}</Mensaje>
      {!visibles ? (
        !error && <Esqueleto texto={`Cargando ${area.nombre}…`} />
      ) : (
        <>
          <Seccion titulo="Avance de hoy" id="ajena-avance">
            {visibles.avance.length === 0 ? (
              <Vacio>Nadie del área tiene tareas asignadas hoy.</Vacio>
            ) : (
              <ul>
                {visibles.avance.map((a) => (
                  <li key={a.usuario.id} className="mb-2 rounded-cc bg-papel px-3.5 py-3">
                    <div className="mb-1.5 flex justify-between gap-2">
                      <span>
                        <strong>{a.usuario.nombre}</strong> <span className="text-tinta-suave">· {a.usuario.puesto}</span>
                      </span>
                      <strong>
                        {a.avance.hechas}/{a.avance.total}
                      </strong>
                    </div>
                    <BarraAvance avance={a.avance} etiqueta={`Avance de ${a.usuario.nombre}`} />
                  </li>
                ))}
              </ul>
            )}
          </Seccion>
          <Seccion titulo="Tareas del área" id="ajena-tareas">
            {visibles.tareas.length === 0 ? (
              <Vacio>El área no tiene tareas cargadas.</Vacio>
            ) : (
              <ul>
                {visibles.tareas.map((t) => (
                  <Tarjeta key={t.id} como="li">
                    <Chip>{t.frecuencia === "SEMANAL" ? "Semanal" : "Diaria"}</Chip>
                    {t.puesto && <Chip>{t.puesto}</Chip>}
                    <TituloTarjeta>
                      <span className="inline-flex items-center gap-2">
                        <Icono nombre={esNombreIcono(t.icono) ? t.icono : "check"} />
                        {t.titulo}
                      </span>
                    </TituloTarjeta>
                    {t.descripcion && <Meta>{t.descripcion}</Meta>}
                  </Tarjeta>
                ))}
              </ul>
            )}
          </Seccion>
        </>
      )}
    </>
  );
}
