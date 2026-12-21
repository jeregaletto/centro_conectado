"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

import { Boton } from "@/components/ui/Boton";
import { Contenido, Encabezado } from "@/components/ui/Encabezado";
import { Icono } from "@/components/ui/Icono";
import { Vacio } from "@/components/ui/Mensaje";
import { Meta, Tarjeta, TituloTarjeta } from "@/components/ui/Tarjeta";
import { useAvisos } from "@/components/ui/Toast";
import { BarraAvance, Seccion } from "@/components/ui/Varios";
import { useAccion } from "@/features/comun/hooks";
import { TarjetaAviso } from "@/features/avisos/TarjetaAviso";
import { Accesos } from "@/features/inicio/Accesos";
import { api } from "@/lib/api";
import { plural, TIPO_EVENTO } from "@/lib/etiquetas";
import { fechaLarga, hora } from "@/lib/fechas";
import type { Aviso, Evento, Inicio } from "@/lib/tipos";
import { useSesion, useUsuario } from "@/stores/usuario";

/**
 * Marca un aviso como leído. El backend baja también sus notificaciones ("Para leer", "Urgente"...),
 * así que después volvemos a leer el contador para que la campanita quede al día.
 */
async function marcarAvisoLeido(id: number): Promise<{ aviso: Aviso; noLeidas: number | null }> {
  const aviso = await api.avisos.marcarLeido(id);
  const noLeidas = await api.notificaciones
    .contador()
    .then((c) => c.noLeidas)
    .catch(() => null); // si falla, la campanita se corrige en su próximo refresco (60 s)
  return { aviso, noLeidas };
}

/** Clave única de una entrada de la agenda: los cambios de horario no tienen id de evento. */
function claveEntrada(e: Evento): string {
  return e.origen === "CAMBIO_HORARIO" ? `aviso-${e.avisoId}` : `evento-${e.id}`;
}

export function PantallaInicio({ inicio, avisoResaltado }: { inicio: Inicio; avisoResaltado: number | null }) {
  const usuario = useUsuario();
  const setNoLeidas = useSesion((s) => s.setNoLeidas);
  const avisar = useAvisos();
  const { ocupadoEn, correr } = useAccion();
  const [fijados, setFijados] = useState(inicio.fijados);
  const [novedades, setNovedades] = useState(inicio.novedades);
  const simple = usuario.vista === "SIMPLE";

  useEffect(() => {
    if (avisoResaltado) document.getElementById(`aviso-${avisoResaltado}`)?.scrollIntoView({ block: "center" });
  }, [avisoResaltado]);

  async function leer(id: number) {
    const r = await correr(`leer-${id}`, () => marcarAvisoLeido(id));
    if (!r.ok) {
      avisar(r.error, "error");
      return;
    }
    const reemplazar = (lista: Aviso[]) => lista.map((a) => (a.id === id ? r.valor.aviso : a));
    setFijados(reemplazar);
    setNovedades(reemplazar);
    if (r.valor.noLeidas !== null) setNoLeidas(r.valor.noLeidas);
    avisar("Listo, quedó como leído");
  }

  const aviso = (a: Aviso) => (
    <TarjetaAviso
      key={a.id}
      aviso={a}
      resaltado={a.id === avisoResaltado}
      acciones={
        a.requiereLectura && !a.leido ? (
          <Boton ocupado={ocupadoEn === `leer-${a.id}`} onClick={() => leer(a.id)}>
            Marcar como leído
          </Boton>
        ) : undefined
      }
    >
      {a.requiereLectura && a.leido && <Meta>Leído</Meta>}
    </TarjetaAviso>
  );

  const tareas = inicio.tareasHoy;
  return (
    <>
      <Encabezado
        antetitulo={`${inicio.saludo} · ${fechaLarga(inicio.fecha)}`}
        titulo={inicio.nombre}
        subtitulo={`${inicio.rolEtiqueta} · ${usuario.sector.nombre}`}
      />
      <Contenido>
        {tareas && tareas.total > 0 && (
          <Link href="/mi-puesto" className="mb-3.5 block rounded-cc bg-papel p-4 text-tinta no-underline">
            <p className="mb-2 text-xl font-bold">
              {tareas.hechas === tareas.total
                ? `¡Listo! Hiciste las ${tareas.total} tareas de hoy`
                : `Hiciste ${tareas.hechas} de ${tareas.total} tareas`}
            </p>
            <BarraAvance avance={tareas} etiqueta="Avance de tus tareas de hoy" />
            <Meta>Tocá para ir a Mi puesto</Meta>
          </Link>
        )}

        {!simple && <Accesos usuario={usuario} inicio={inicio} />}

        {simple && inicio.pedidosPendientes > 0 && (
          <Tarjeta href="/pedidos" acento="primario">
            <TituloTarjeta>
              <span className="inline-flex items-center gap-2">
                <Icono nombre="flechas" />
                {plural(inicio.pedidosPendientes, "pedido pendiente", "pedidos pendientes")} para tu área
              </span>
            </TituloTarjeta>
            <Meta>Tocá para verlos</Meta>
          </Tarjeta>
        )}

        <Seccion titulo="Importante" id="t-importante">
          {fijados.length ? <div className="escalonada">{fijados.map(aviso)}</div> : <Vacio>No hay avisos importantes. Todo al día.</Vacio>}
        </Seccion>

        <Seccion titulo="Agenda de hoy" id="t-agenda">
          {inicio.agendaHoy.length ? (
            <div className="escalonada">
            {inicio.agendaHoy.map((e) => (
              <Tarjeta key={claveEntrada(e)} href={e.enlace ?? `/agenda?evento=${e.id}`}>
                <TituloTarjeta>
                  {e.todoElDia ? "Desde hoy" : hora(e.inicio)} · {e.titulo}
                </TituloTarjeta>
                {e.origen === "CAMBIO_HORARIO" ? (
                  <Meta>Cambio de horario · Tocá para ver el aviso</Meta>
                ) : (
                  e.tipo === "ATENEO" && <Meta>{TIPO_EVENTO.ATENEO}</Meta>
                )}
                {e.lugar && (
                  <Meta className="flex items-center gap-1">
                    <Icono nombre="lugar" className="size-4" /> {e.lugar}
                  </Meta>
                )}
              </Tarjeta>
            ))}
            </div>
          ) : (
            <Vacio>Hoy no hay eventos.</Vacio>
          )}
          {!simple && (
            <p>
              <Link href="/agenda" className="font-bold">
                Ver toda la agenda
              </Link>
            </p>
          )}
        </Seccion>

        <Seccion titulo="Novedades" id="t-novedades">
          {novedades.length ? novedades.map(aviso) : <Vacio>Sin novedades esta semana.</Vacio>}
        </Seccion>

        {simple && (
          // Vista simple: la barra conserva sus 4 botones; desde acá se llega a la cuenta (cerrar sesión, contraseña).
          <Tarjeta href="/mas" className="mt-6">
            <TituloTarjeta>
              <span className="inline-flex items-center gap-2">
                <Icono nombre="menu" /> Mi cuenta
              </span>
            </TituloTarjeta>
            <Meta>Cerrar sesión, cambiar contraseña y más</Meta>
          </Tarjeta>
        )}
      </Contenido>
    </>
  );
}
