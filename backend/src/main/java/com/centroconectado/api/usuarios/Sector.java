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

@Entity
@Table(name = "sectores")
public class Sector {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String codigo;

    @Column(nullable = false, length = 120)
    private String nombre;

    @Column(length = 500)
    private String descripcion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TipoArea tipo = TipoArea.ASISTENCIAL;

    /** Servicio que agrupa sub-áreas (p. ej. «Reh. física y consultorios»). Null si el área no tiene grupo. */
    @Column(length = 80)
    private String grupo;

    /** Orden en que se listan, el del PDF de indicaciones. */
    @Column(nullable = false)
    private int orden = 100;

    /** Si la persona la puede elegir como su área. Conducción y docencia: no (las asigna Gestión). */
    @Column(nullable = false)
    private boolean seleccionable = true;

    /**
     * Hash BCrypt del código para ver el área en solo lectura sin pertenecer a ella (modo demo). Null: el área no
     * se puede desbloquear. Lo completa el DataSeeder; nunca se devuelve en un DTO.
     */
    @Column(name = "codigo_acceso_hash", length = 100)
    private String codigoAccesoHash;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "referente_id")
    private Usuario referente;

    protected Sector() {
    }

    public Sector(String codigo, String nombre, String descripcion) {
        this.codigo = codigo;
        this.nombre = nombre;
        this.descripcion = descripcion;
    }

    public Sector(String codigo, String nombre, String descripcion, TipoArea tipo, String grupo, int orden,
                  boolean seleccionable) {
        this(codigo, nombre, descripcion);
        this.tipo = tipo;
        this.grupo = grupo;
        this.orden = orden;
        this.seleccionable = seleccionable;
    }

    public Long getId() { return id; }
    public String getCodigo() { return codigo; }
    public void setCodigo(String codigo) { this.codigo = codigo; }
    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }
    public String getDescripcion() { return descripcion; }
    public void setDescripcion(String descripcion) { this.descripcion = descripcion; }
    public TipoArea getTipo() { return tipo; }
    public void setTipo(TipoArea tipo) { this.tipo = tipo; }
    public String getGrupo() { return grupo; }
    public void setGrupo(String grupo) { this.grupo = grupo; }
    public int getOrden() { return orden; }
    public void setOrden(int orden) { this.orden = orden; }
    public boolean isSeleccionable() { return seleccionable; }
    public void setSeleccionable(boolean seleccionable) { this.seleccionable = seleccionable; }
    public String getCodigoAccesoHash() { return codigoAccesoHash; }
    public void setCodigoAccesoHash(String codigoAccesoHash) { this.codigoAccesoHash = codigoAccesoHash; }
    public Usuario getReferente() { return referente; }
    public void setReferente(Usuario referente) { this.referente = referente; }
}
