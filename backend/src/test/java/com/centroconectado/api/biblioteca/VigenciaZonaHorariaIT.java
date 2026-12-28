package com.centroconectado.api.biblioteca;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.centroconectado.api.avisos.Aviso;
import com.centroconectado.api.avisos.AvisoRepository;
import com.centroconectado.api.biblioteca.asistente.FragmentoRecuperado;
import com.centroconectado.api.biblioteca.asistente.RecuperadorFragmentos;
import com.centroconectado.api.biblioteca.dto.DocumentoDto;
import com.centroconectado.api.biblioteca.ingesta.FragmentoRepository;
import com.centroconectado.api.biblioteca.ingesta.FragmentoRepository.NuevoFragmento;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.soporte.AsistenteConPgvector;
import com.centroconectado.api.soporte.EmbeddingsDePrueba;
import com.centroconectado.api.usuarios.Usuario;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * La vigencia de un documento tiene que significar lo mismo en el listado (Hibernate) y en la búsqueda del asistente
 * (JDBC directo), sin depender de la zona horaria de la JVM. Acá la JVM corre en UTC y el reloj está fijo en hora
 * argentina: el borde de vencimiento (vigente_hasta >= ahora) tiene que dar el mismo resultado en los dos caminos, y
 * las columnas tienen que guardar la hora local argentina que se escribió, la lea quien la lea.
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA,
        // Contexto propio: sus conexiones y su reloj no se comparten con los demás IT, que corren con la zona del equipo.
        "prueba.jvm-en-utc=true"})
@ActiveProfiles("test")
@Import({AsistenteConPgvector.class, VigenciaZonaHorariaIT.RelojFijo.class})
class VigenciaZonaHorariaIT {

    private static final ZoneId ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");
    /** 10:00 en Buenos Aires, 13:00 en UTC. */
    private static final Instant INSTANTE_FIJO = Instant.parse("2026-12-14T13:00:00Z");
    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 14, 10, 0);

    private static TimeZone zonaOriginal;

    @TestConfiguration(proxyBeanMethods = false)
    static class RelojFijo {
        @Bean
        @Primary
        Clock relojFijo() {
            return Clock.fixed(INSTANTE_FIJO, ARGENTINA);
        }
    }

    @Autowired private BibliotecaService biblioteca;
    @Autowired private DocumentoRepository documentos;
    @Autowired private FragmentoRepository fragmentos;
    @Autowired private RecuperadorFragmentos recuperador;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private AvisoRepository avisos;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;

    private final List<Long> creados = new ArrayList<>();

    /** Antes de crear el contexto: Hibernate y el driver leen la zona de la JVM cuando convierten fechas. */
    @BeforeAll
    static void jvmEnUtc() {
        zonaOriginal = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }

    @AfterAll
    static void restaurarZona() {
        TimeZone.setDefault(zonaOriginal);
    }

    @AfterEach
    void borrarLoCreado() {
        creados.forEach(id -> {
            fragmentos.borrarDeDocumento(id);
            documentos.deleteById(id);
        });
        creados.clear();
    }

    @Test
    void laPruebaCorreConLaJvmEnUtcYElRelojEnHoraArgentina() {
        assertThat(ZoneId.systemDefault().getId()).isIn("UTC", "Etc/UTC");
        assertThat(clock.getZone()).isEqualTo(ARGENTINA);
        assertThat(LocalDateTime.now(clock)).isEqualTo(AHORA);
    }

    @ParameterizedTest(name = "vigente_hasta = ahora + {0} s")
    @ValueSource(longs = {-60, -1, 0, 1, 60})
    void elListadoYElAsistenteCoincidenEnElBordeDeVencimiento(long segundos) {
        boolean esperado = segundos >= 0; // el borde es inclusivo: vigente_hasta >= ahora
        String codigo = "BORDE-" + (segundos < 0 ? "MENOS-" : "MAS-") + Math.abs(segundos);
        long id = crearDocumento(codigo, AHORA, AHORA.plusSeconds(segundos));
        UsuarioAutenticado terapista = UsuarioAutenticado.de(usuario("terapista"));

        boolean enElListado = biblioteca.listar(terapista, null, null, null).stream()
                .map(DocumentoDto::id).anyMatch(visto -> visto == id);
        boolean enLaBusqueda = recuperador.buscar(EmbeddingsDePrueba.vectorizar(codigo),
                        AlcanceDocumentos.de(terapista, LocalDateTime.now(clock)), EmbeddingsDePrueba.MODELO, 5).stream()
                .map(FragmentoRecuperado::documentoId).anyMatch(visto -> visto == id);

        assertThat(enElListado).as("listado (Hibernate)").isEqualTo(esperado);
        assertThat(enLaBusqueda).as("búsqueda del asistente (JDBC)").isEqualTo(esperado);
    }

    @Test
    void lasColumnasGuardanLaHoraLocalArgentinaQueEscribioJpa() {
        LocalDateTime publicado = AHORA.minusDays(3);
        LocalDateTime vence = AHORA.plusDays(7).plusMinutes(30);
        long id = crearDocumento("COLUMNAS-JPA", publicado, vence);

        LocalDateTime publicadoEnLaColumna = jdbc.queryForObject(
                "SELECT publicado_en FROM documentos WHERE id = ?", LocalDateTime.class, id);
        LocalDateTime venceEnLaColumna = jdbc.queryForObject(
                "SELECT vigente_hasta FROM documentos WHERE id = ?", LocalDateTime.class, id);

        assertThat(publicadoEnLaColumna).as("publicado_en leído por JDBC").isEqualTo(publicado);
        assertThat(venceEnLaColumna).as("vigente_hasta leído por JDBC").isEqualTo(vence);
    }

    @Test
    void loQueEscribeJdbcLoLeeIgualJpa() {
        long id = crearDocumento("COLUMNAS-JDBC", AHORA.minusDays(1), AHORA.plusDays(1));
        LocalDateTime nuevoVencimiento = AHORA.plusHours(5).plusMinutes(15);
        LocalDateTime nuevaPublicacion = AHORA.minusHours(2);

        jdbc.update("UPDATE documentos SET vigente_hasta = ?, publicado_en = ? WHERE id = ?",
                nuevoVencimiento, nuevaPublicacion, id);

        Documento leido = documentos.findById(id).orElseThrow();
        assertThat(leido.getVigenteHasta()).as("vigente_hasta leído por JPA").isEqualTo(nuevoVencimiento);
        assertThat(leido.getPublicadoEn()).as("publicado_en leído por JPA").isEqualTo(nuevaPublicacion);
    }

    @Test
    void unaFechaSinHoraSeGuardaConElDiaQueSeEscribio() {
        LocalDate dia = AHORA.toLocalDate().plusDays(1);
        Aviso aviso = avisos.findAll().get(0);
        Long id = aviso.getId();

        aviso.setRigeDesde(dia);
        avisos.save(aviso);

        LocalDate enLaColumna = jdbc.queryForObject("SELECT rige_desde FROM avisos WHERE id = ?", LocalDate.class, id);
        assertThat(enLaColumna).as("rige_desde leído por JDBC").isEqualTo(dia);
    }

    // --- Ayudas ---

    /** Un documento general (lo ve cualquiera), escrito por JPA, con un fragmento indexado que lleva el código. */
    private long crearDocumento(String codigo, LocalDateTime publicadoEn, LocalDateTime vigenteHasta) {
        Documento d = new Documento("Prueba de zona horaria " + codigo, null, CategoriaDocumento.PROTOCOLO,
                "/docs/prueba.pdf", null, "1.0", usuario("comunicacion"), publicadoEn, vigenteHasta);
        d = documentos.save(d);
        creados.add(d.getId());
        fragmentos.reemplazar(d.getId(), "1.0", EmbeddingsDePrueba.MODELO, AHORA,
                List.of(new NuevoFragmento(0, codigo, EmbeddingsDePrueba.vectorizar(codigo))));
        return d.getId();
    }

    private Usuario usuario(String nombre) {
        return usuarios.findByUsuarioIgnoreCase(nombre).orElseThrow();
    }
}
