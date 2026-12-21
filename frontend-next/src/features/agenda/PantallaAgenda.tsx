"use client";

import { useEffect, useState } from "react";

import { Boton, EnlaceBoton } from "@/components/ui/Boton";
import { Contenido, Encabezado } from "@/components/ui/Encabezado";
import { Icono } from "@/components/ui/Icono";
import { Esqueleto } from "@/components/ui/Esqueleto";
import { Mensaje, Vacio } from "@/components/ui/Mensaje";
import { Acciones, Chip, Meta, Tarjeta, TituloTarjeta } from "@/components/ui/Tarjeta";
import { useAvisos } from "@/components/ui/Toast";
import { useAccion, useConsulta } from "@/features/comun/hooks";
import { api } from "@/lib/api";
import { ICONO_EVENTO, TIPO_EVENTO, TONO_EVENTO } from "@/lib/etiquetas";
import { diaDe, fecha, fechaHora, fechaLarga, hora, hoy, sumarDias } from "@/lib/fechas";
import { permitidos, TIPOS_EVENTO } from "@/lib/facultades";
import type { AlcanceAgenda, Evento, Fecha } from "@/lib/tipos";
import { useUsuario } from "@/stores/usuario";

/** Descarga el .ics por el proxy (con la cookie) y lo ofrece como archivo. */
async function descargarIcs(id: number) {
  const blob = await api.agenda.ics(id);
  const url = URL.createObjectURL(blob);
  const a = Object.assign(document.createElement("a"), { href: url, download: `evento-${id}.ics` });
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** Id del elemento de una entrada: los cambios de horario no tienen id de evento, se identifican por su aviso. */
export function idEntrada(e: Evento): string {
  return e.origen === "CAMBIO_HORARIO" ? `aviso-${e.avisoId}` : `evento-${e.id}`;
}

export const OPCIONES_ALCANCE: { valor: AlcanceAgenda; texto: string }[] = [
  { valor: "SECTOR", texto: "Mi sector" },
  { valor: "CENTRO", texto: "Todo el Centro" },
];

/** Filtro de la Agenda: dos opciones excluyentes (radios nativos con aspecto de botones). */
function FiltroAlcance({ valor, alCambiar }: { valor: AlcanceAgenda; alCambiar: (a: AlcanceAgenda) => void }) {
  return (
    <fieldset className="mb-3.5">
      <legend className="sr-only">Mostrar</legend>
      <div className="inline-flex gap-1 rounded-cc bg-pared-2 p-1">
        {OPCIONES_ALCANCE.map((o) => (
          <label
            key={o.valor}
            className={
              "inline-flex min-h-11 cursor-pointer items-center rounded-[9px] px-3 font-bold text-tinta-suave simple:min-h-14 " +
              "has-[:checked]:bg-papel has-[:checked]:text-tinta has-[:checked]:shadow-[0_1px_0_var(--borde)] " +
              "has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-primario"
            }
          >
            <input
              type="radio"
              name="alcance-agenda"
              value={o.valor}
              checked={valor === o.valor}
              onChange={() => alCambiar(o.valor)}
              className="sr-only"
            />
            {o.texto}
          </label>
        ))}
      </div>
    </fieldset>
  );
}

interface Props {
  /** Día de hoy en Buenos Aires, calculado por el servidor al momento del pedido. */
  hoy: Fecha;
  desdeInicial: Fecha;
  alcanceInicial: AlcanceAgenda;
  eventosIniciales: Evento[];
  eventoResaltado: number | null;
}

export function PantallaAgenda({ hoy: hoyDia, desdeInicial, alcanceInicial, eventosIniciales, eventoResaltado }: Props) {
  const usuario = useUsuario();
  const avisar = useAvisos();
  const { ocupadoEn, correr } = useAccion();
  const [desde, setDesde] = useState(desdeInicial);
  const [alcance, setAlcance] = useState<AlcanceAgenda>(alcanceInicial);
  const hasta = sumarDias(desde, 6);
  // El filtro lo aplica el backend: cambiar de opción vuelve a pedir la semana.
  const { datos: eventos, error, cargando } = useConsulta(
    `${desde}|${alcance}`,
    () => api.agenda.listar(desde, hasta, alcance),
    eventosIniciales,
  );

  useEffect(() => {
    if (eventoResaltado) document.getElementById(`evento-${eventoResaltado}`)?.scrollIntoView({ block: "center" });
  }, [eventoResaltado]);

  async function agregar(id: number) {
    const r = await correr(`ics-${id}`, () => descargarIcs(id));
    avisar(r.ok ? "Abrí el archivo descargado para sumarlo a tu calendario" : r.error, r.ok ? "ok" : "error");
  }

  const porDia = new Map<Fecha, Evento[]>();
  for (const e of eventos ?? []) {
    const d = diaDe(e.inicio);
    porDia.set(d, [...(porDia.get(d) ?? []), e]);
  }

  return (
    <>
      <Encabezado titulo="Agenda" subtitulo={`Del ${fecha(desde)} al ${fecha(hasta)}`} />
      <Contenido>
        <FiltroAlcance valor={alcance} alCambiar={setAlcance} />
        <div className="mb-3.5 flex flex-wrap gap-2">
          <Boton variante="secundario" tamano="chico" onClick={() => setDesde(sumarDias(desde, -7))}>
            Semana anterior
          </Boton>
          <Boton variante="secundario" tamano="chico" onClick={() => setDesde(hoy())}>
            Hoy
          </Boton>
          <Boton variante="secundario" tamano="chico" onClick={() => setDesde(sumarDias(desde, 7))}>
            Semana siguiente
          </Boton>
          {permitidos(usuario, TIPOS_EVENTO).length > 0 && (
            <EnlaceBoton href="/publicar?tipo=evento" tamano="chico">
              Nuevo evento
            </EnlaceBoton>
          )}
        </div>

        <Mensaje tipo="error">{error}</Mensaje>
        <div aria-live="polite" aria-busy={cargando}>
          {cargando ? (
            <Esqueleto />
          ) : porDia.size === 0 ? (
            !error && (
              <Vacio>
                {alcance === "SECTOR"
                  ? "No hay nada para tu sector esta semana. Probá con «Todo el Centro» o con la semana siguiente."
                  : "No hay eventos esta semana. Probá con la semana siguiente."}
              </Vacio>
            )
          ) : (
            <div className="escalonada">
            {[...porDia.keys()].sort().map((dia) => (
              <section key={dia} aria-label={fechaLarga(dia)}>
                <h2 className="mt-6 mb-2.5 text-[19px] font-bold first-letter:uppercase first:mt-1">
                  {dia === hoyDia ? `Hoy, ${fechaLarga(dia)}` : fechaLarga(dia)}
                </h2>
                {porDia.get(dia)?.map((e) => {
                  const resaltado = e.origen === "EVENTO" && e.id === eventoResaltado;
                  return (
                    <Tarjeta
                      key={idEntrada(e)}
                      id={idEntrada(e)}
                      acento={resaltado ? "primario" : e.origen === "CAMBIO_HORARIO" ? "alerta" : "neutro"}
                      className={resaltado ? "ring-3 ring-primario" : ""}
                    >
                      {e.origen === "CAMBIO_HORARIO" ? (
                        <Chip tono="alerta">
                          <Icono nombre="reloj" className="size-4" /> Cambio de horario
                        </Chip>
                      ) : (
                        e.tipo && (
                          <Chip tono={TONO_EVENTO[e.tipo]}>
                            <Icono nombre={ICONO_EVENTO[e.tipo]} className="size-4" /> {TIPO_EVENTO[e.tipo]}
                          </Chip>
                        )
                      )}
                      {e.soloReferentes && <Chip tono="apagado">Equipo de gestión</Chip>}
                      <TituloTarjeta>
                        {e.todoElDia
                          ? "Empieza a regir"
                          : `${hora(e.inicio)} a ${diaDe(e.inicio) === diaDe(e.fin) ? hora(e.fin) : fechaHora(e.fin)}`}{" "}
                        · {e.titulo}
                      </TituloTarjeta>
                      {e.lugar && (
                        <Meta className="flex items-center gap-1">
                          <Icono nombre="lugar" className="size-4" /> {e.lugar}
                        </Meta>
                      )}
                      {e.descripcion && <p className="mt-1.5 whitespace-pre-line">{e.descripcion}</p>}
                      <Meta>
                        {e.soloReferentes
                          ? "Para referentes y Dirección"
                          : e.sectores.length
                            ? `Para ${e.sectores.join(", ")}`
                            : "Para todo el Centro"}{" "}
                        · Publicó {e.autor}
                      </Meta>
                      <Acciones>
                        {e.origen === "CAMBIO_HORARIO" && e.enlace ? (
                          // Solo lectura: se edita el aviso, no la Agenda.
                          <EnlaceBoton href={e.enlace} variante="secundario" tamano="chico">
                            Ver el aviso
                          </EnlaceBoton>
                        ) : (
                          e.id !== null && (
                            <Boton
                              variante="secundario"
                              tamano="chico"
                              ocupado={ocupadoEn === `ics-${e.id}`}
                              onClick={() => e.id !== null && agregar(e.id)}
                            >
                              <Icono nombre="descargar" className="size-5" /> Agregar a mi calendario
                            </Boton>
                          )
                        )}
                      </Acciones>
                    </Tarjeta>
                  );
                })}
              </section>
            ))}
            </div>
          )}
        </div>
      </Contenido>
    </>
  );
}
