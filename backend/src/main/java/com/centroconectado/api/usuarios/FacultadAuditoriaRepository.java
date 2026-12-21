package com.centroconectado.api.usuarios;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FacultadAuditoriaRepository extends JpaRepository<FacultadAuditoria, Long> {

    List<FacultadAuditoria> findByUsuarioIdOrderByFechaDescIdDesc(Long usuarioId);
}
