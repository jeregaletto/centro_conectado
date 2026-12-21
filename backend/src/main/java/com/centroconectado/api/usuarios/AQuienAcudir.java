package com.centroconectado.api.usuarios;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "a_quien_acudir")
public class AQuienAcudir {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String tema;

    @Column(length = 500)
    private String descripcion;

    /** Null cuando el destino no es un área fija (el Buzón) o es el área de quien consulta. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sector_id")
    private Sector sector;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contacto_id")
    private Usuario contacto;

    @Column(nullable = false)
    private int orden;

    /** El área de quien consulta, y su referente: la resuelve el backend en cada pedido. */
    @Column(name = "area_propia", nullable = false)
    private boolean areaPropia;

    /** Texto del destino cuando no es un área (por ejemplo, «Buzón»). */
    @Column(length = 120)
    private String destino;

    /** Ruta de la app para ir directo (por ejemplo, /buzon). */
    @Column(length = 200)
    private String enlace;

    protected AQuienAcudir() {
    }

    public AQuienAcudir(String tema, String descripcion, Sector sector, Usuario contacto, int orden) {
        this.tema = tema;
        this.descripcion = descripcion;
        this.sector = sector;
        this.contacto = contacto;
        this.orden = orden;
    }

    /** Fila que apunta al área de quien consulta (su jefe o referente). */
    public static AQuienAcudir alAreaPropia(String tema, String descripcion, String destino, int orden) {
        AQuienAcudir a = new AQuienAcudir(tema, descripcion, null, null, orden);
        a.areaPropia = true;
        a.destino = destino;
        return a;
    }

    /** Fila que apunta a una pantalla de la app (por ejemplo, el Buzón), no a un área. */
    public static AQuienAcudir aPantalla(String tema, String descripcion, String destino, String enlace, int orden) {
        AQuienAcudir a = new AQuienAcudir(tema, descripcion, null, null, orden);
        a.destino = destino;
        a.enlace = enlace;
        return a;
    }

    public Long getId() { return id; }
    public String getTema() { return tema; }
    public String getDescripcion() { return descripcion; }
    public Sector getSector() { return sector; }
    public Usuario getContacto() { return contacto; }
    public int getOrden() { return orden; }
    public boolean isAreaPropia() { return areaPropia; }
    public String getDestino() { return destino; }
    public String getEnlace() { return enlace; }
}
