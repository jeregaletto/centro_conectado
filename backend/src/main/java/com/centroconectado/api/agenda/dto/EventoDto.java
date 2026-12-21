package com.centroconectado.api.agenda.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import com.centroconectado.api.agenda.Evento;
import com.centroconectado.api.agenda.OrigenAgenda;
import com.centroconectado.api.agenda.TipoEvento;
import com.centroconectado.api.avisos.Aviso;
import com.centroconectado.api.avisos.AvisoService;
import com.centroconectado.api.usuarios.Sector;

/**
 * Una entrada de la Agenda: un evento, o un cambio de horario derivado de su aviso el día que empieza a regir.
 *
 * @param id             id del evento; null en las entradas derivadas de un aviso
 * @param tipo           tipo del evento; null en las entradas derivadas de un aviso
 * @param origen         de dónde sale la entrada
 * @param avisoId        el aviso del que sale (solo en cambios de horario)
 * @param enlace         a dónde lleva la entrada en la app (solo en cambios de horario: al aviso)
 * @param soloLectura    true si no se edita desde la Agenda (se edita el aviso)
 * @param todoElDia      true si dura todo el día (los cambios de horario)
 * @param soloReferentes true si es solo para el equipo de gestión (referentes y Dirección)
 * @param sectores       vacío = todo el Centro
 */
public record EventoDto(Long id, String titulo, String descripcion, TipoEvento tipo, String lugar,
                        LocalDateTime inicio, LocalDateTime fin, Integer recordatorioMinutos, String autor,
                        List<String> sectores, OrigenAgenda origen, Long avisoId, String enlace,
                        boolean soloLectura, boolean todoElDia, boolean soloReferentes) {

    public static EventoDto de(Evento e) {
        return new EventoDto(e.getId(), e.getTitulo(), e.getDescripcion(), e.getTipo(), e.getLugar(), e.getInicio(),
                e.getFin(), e.getRecordatorioMinutos(), e.getAutor().getNombreCompleto(), nombres(e.getSectores()),
                OrigenAgenda.EVENTO, null, null, false, false, e.isSoloReferentes());
    }

    /** El cambio de horario el día que rige: todo derivado del aviso, nada se copia. */
    public static EventoDto deCambioDeHorario(Aviso a) {
        return new EventoDto(null, a.getTitulo(), a.getCuerpo(), null, null, a.getRigeDesde().atStartOfDay(),
                a.getRigeDesde().atTime(23, 59), null, a.getAutor().getNombreCompleto(), nombres(a.getSectores()),
                OrigenAgenda.CAMBIO_HORARIO, a.getId(), AvisoService.linkDe(a.getId()), true, true, false);
    }

    private static List<String> nombres(Set<Sector> sectores) {
        return sectores.stream().map(Sector::getNombre).sorted().toList();
    }
}
