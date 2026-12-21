package com.centroconectado.api.usuarios;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Registro de auditoría de una facultad asignada o quitada. No se edita ni se borra. */
@Entity
@Table(name = "facultades_auditoria")
public class FacultadAuditoria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private FacultadPublicacion facultad;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccionFacultad accion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false)
    private Usuario actor;

    @Column(nullable = false)
    private LocalDateTime fecha;

    protected FacultadAuditoria() {
    }

    public FacultadAuditoria(Usuario usuario, FacultadPublicacion facultad, AccionFacultad accion, Usuario actor,
                             LocalDateTime fecha) {
        this.usuario = usuario;
        this.facultad = facultad;
        this.accion = accion;
        this.actor = actor;
        this.fecha = fecha;
    }

    public Long getId() { return id; }
    public Usuario getUsuario() { return usuario; }
    public FacultadPublicacion getFacultad() { return facultad; }
    public AccionFacultad getAccion() { return accion; }
    public Usuario getActor() { return actor; }
    public LocalDateTime getFecha() { return fecha; }
}
