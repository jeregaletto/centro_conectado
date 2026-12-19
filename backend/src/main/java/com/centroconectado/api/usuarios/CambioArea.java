package com.centroconectado.api.usuarios;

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

import java.time.LocalDateTime;

/** Registro de auditoría de un cambio de área. No se edita ni se borra. */
@Entity
@Table(name = "cambios_area")
public class CambioArea {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sector_anterior_id", nullable = false)
    private Sector sectorAnterior;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sector_nuevo_id", nullable = false)
    private Sector sectorNuevo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "hecho_por_id", nullable = false)
    private Usuario hechoPor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrigenCambioArea origen;

    @Column(name = "cambiado_en", nullable = false)
    private LocalDateTime cambiadoEn;

    protected CambioArea() {
    }

    public CambioArea(Usuario usuario, Sector sectorAnterior, Sector sectorNuevo, Usuario hechoPor,
                      OrigenCambioArea origen, LocalDateTime cambiadoEn) {
        this.usuario = usuario;
        this.sectorAnterior = sectorAnterior;
        this.sectorNuevo = sectorNuevo;
        this.hechoPor = hechoPor;
        this.origen = origen;
        this.cambiadoEn = cambiadoEn;
    }

    public Long getId() { return id; }
    public Usuario getUsuario() { return usuario; }
    public Sector getSectorAnterior() { return sectorAnterior; }
    public Sector getSectorNuevo() { return sectorNuevo; }
    public Usuario getHechoPor() { return hechoPor; }
    public OrigenCambioArea getOrigen() { return origen; }
    public LocalDateTime getCambiadoEn() { return cambiadoEn; }
}
