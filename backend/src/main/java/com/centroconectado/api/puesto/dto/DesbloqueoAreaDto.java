package com.centroconectado.api.puesto.dto;

import java.time.Instant;

/**
 * Desbloqueo de un área ajena. El token va en el encabezado X-Acceso-Area de cada lectura de esa área; el
 * frontend lo guarda en una cookie HttpOnly y nunca lo expone al navegador.
 */
public record DesbloqueoAreaDto(Long sectorId, String sectorNombre, String token, Instant expiraEn) {
}
