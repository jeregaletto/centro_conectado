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

@Entity
@Table(name = "usuarios")
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** DNI o legajo: maestranza no siempre tiene email institucional. */
    @Column(nullable = false, unique = true, length = 40)
    private String usuario;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 80)
    private String nombre;

    @Column(nullable = false, length = 80)
    private String apellido;

    @Column(length = 150)
    private String email;

    @Column(length = 40)
    private String telefono;

    @Column(length = 20)
    private String interno;

    @Column(nullable = false, length = 80)
    private String puesto;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Rol rol;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sector_id", nullable = false)
    private Sector sector;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(name = "debe_cambiar_password", nullable = false)
    private boolean debeCambiarPassword = true;

    /** FALSE: en el próximo ingreso tiene que confirmar o elegir su área (altas nuevas). */
    @Column(name = "area_confirmada", nullable = false)
    private boolean areaConfirmada = false;

    /** Último cambio de área hecho por la propia persona: limita a uno cada 24 h. */
    @Column(name = "area_cambiada_en")
    private LocalDateTime areaCambiadaEn;

    /** Los JWT emitidos antes de este momento dejan de valer: llevan el área o el rol viejos. */
    @Column(name = "tokens_validos_desde")
    private LocalDateTime tokensValidosDesde;

    @Column(name = "creado_en", nullable = false)
    private LocalDateTime creadoEn;

    protected Usuario() {
    }

    public Usuario(String usuario, String passwordHash, String nombre, String apellido, String puesto, Rol rol,
                   Sector sector, LocalDateTime creadoEn) {
        this.usuario = usuario;
        this.passwordHash = passwordHash;
        this.nombre = nombre;
        this.apellido = apellido;
        this.puesto = puesto;
        this.rol = rol;
        this.sector = sector;
        this.creadoEn = creadoEn;
    }

    public String getNombreCompleto() {
        return nombre + " " + apellido;
    }

    public Long getId() { return id; }
    public String getUsuario() { return usuario; }
    public void setUsuario(String usuario) { this.usuario = usuario; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }
    public String getApellido() { return apellido; }
    public void setApellido(String apellido) { this.apellido = apellido; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getTelefono() { return telefono; }
    public void setTelefono(String telefono) { this.telefono = telefono; }
    public String getInterno() { return interno; }
    public void setInterno(String interno) { this.interno = interno; }
    public String getPuesto() { return puesto; }
    public void setPuesto(String puesto) { this.puesto = puesto; }
    public Rol getRol() { return rol; }
    public void setRol(Rol rol) { this.rol = rol; }
    public Sector getSector() { return sector; }
    public void setSector(Sector sector) { this.sector = sector; }
    public boolean isActivo() { return activo; }
    public void setActivo(boolean activo) { this.activo = activo; }
    public boolean isDebeCambiarPassword() { return debeCambiarPassword; }
    public void setDebeCambiarPassword(boolean debeCambiarPassword) { this.debeCambiarPassword = debeCambiarPassword; }
    public LocalDateTime getCreadoEn() { return creadoEn; }
    public boolean isAreaConfirmada() { return areaConfirmada; }
    public void setAreaConfirmada(boolean areaConfirmada) { this.areaConfirmada = areaConfirmada; }
    public LocalDateTime getAreaCambiadaEn() { return areaCambiadaEn; }
    public void setAreaCambiadaEn(LocalDateTime areaCambiadaEn) { this.areaCambiadaEn = areaCambiadaEn; }
    public LocalDateTime getTokensValidosDesde() { return tokensValidosDesde; }
    public void setTokensValidosDesde(LocalDateTime tokensValidosDesde) { this.tokensValidosDesde = tokensValidosDesde; }
}
