package com.centroconectado.api.usuarios.dto;

import com.centroconectado.api.usuarios.AQuienAcudir;
import com.centroconectado.api.usuarios.Sector;

/**
 * Una fila de «A quién acudir».
 *
 * @param sector     el área a la que se acude; null si el destino es una pantalla (el Buzón)
 * @param contacto   la persona; null si no hay una asignada
 * @param destino    texto del destino cuando no es solo un área («Buzón», «Tu jefe o referente»)
 * @param enlace     ruta de la app para ir directo (/buzon)
 * @param areaPropia true si la fila apunta al área de quien consulta
 */
public record AQuienAcudirDto(Long id, String tema, String descripcion, SectorResumenDto sector,
                              ContactoDto contacto, String destino, String enlace, boolean areaPropia) {

    public static AQuienAcudirDto de(AQuienAcudir a) {
        return new AQuienAcudirDto(a.getId(), a.getTema(), a.getDescripcion(), SectorResumenDto.de(a.getSector()),
                ContactoDto.de(a.getContacto()), a.getDestino(), a.getEnlace(), false);
    }

    /** La fila del área propia, resuelta con el área de quien consulta y su referente. */
    public static AQuienAcudirDto deAreaPropia(AQuienAcudir a, Sector areaPropia) {
        return new AQuienAcudirDto(a.getId(), a.getTema(), a.getDescripcion(), SectorResumenDto.de(areaPropia),
                ContactoDto.de(areaPropia.getReferente()), a.getDestino(), a.getEnlace(), true);
    }
}
