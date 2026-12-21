package com.centroconectado.api.usuarios;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Una facultad de publicación asignada a una persona. Quitarla borra la fila (queda en la auditoría). */
@Entity
@Table(name = "usuario_facultades")
public class UsuarioFacultad {

    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "usuario_id", nullable = false)
        private Long usuarioId;

        @Enumerated(EnumType.STRING)
        @Column(nullable = false, length = 40)
        private FacultadPublicacion facultad;

        protected Id() {
        }

        public Id(Long usuarioId, FacultadPublicacion facultad) {
            this.usuarioId = usuarioId;
            this.facultad = facultad;
        }

        public Long getUsuarioId() {
            return usuarioId;
        }

        public FacultadPublicacion getFacultad() {
            return facultad;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Id otro && Objects.equals(usuarioId, otro.usuarioId) && facultad == otro.facultad;
        }

        @Override
        public int hashCode() {
            return Objects.hash(usuarioId, facultad);
        }
    }

    @EmbeddedId
    private Id id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "asignada_por", nullable = false)
    private Usuario asignadaPor;

    @Column(name = "asignada_en", nullable = false)
    private LocalDateTime asignadaEn;

    protected UsuarioFacultad() {
    }

    public UsuarioFacultad(Long usuarioId, FacultadPublicacion facultad, Usuario asignadaPor, LocalDateTime asignadaEn) {
        this.id = new Id(usuarioId, facultad);
        this.asignadaPor = asignadaPor;
        this.asignadaEn = asignadaEn;
    }

    public Id getId() { return id; }
    public Long getUsuarioId() { return id.getUsuarioId(); }
    public FacultadPublicacion getFacultad() { return id.getFacultad(); }
    public Usuario getAsignadaPor() { return asignadaPor; }
    public LocalDateTime getAsignadaEn() { return asignadaEn; }
}
