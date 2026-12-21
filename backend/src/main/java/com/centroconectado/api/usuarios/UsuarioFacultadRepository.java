package com.centroconectado.api.usuarios;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UsuarioFacultadRepository extends JpaRepository<UsuarioFacultad, UsuarioFacultad.Id> {

    List<UsuarioFacultad> findByIdUsuarioId(Long usuarioId);
}
