package com.centroconectado.api.usuarios;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CambioAreaRepository extends JpaRepository<CambioArea, Long> {

    List<CambioArea> findByUsuarioIdOrderByCambiadoEnDesc(Long usuarioId);
}
