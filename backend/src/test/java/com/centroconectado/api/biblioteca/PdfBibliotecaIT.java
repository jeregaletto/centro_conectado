package com.centroconectado.api.biblioteca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.centroconectado.api.biblioteca.dto.GuardarDocumentoRequest;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.seed.DataSeeder;
import com.centroconectado.api.soporte.AsistenteConPgvector;
import com.centroconectado.api.usuarios.UsuarioRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * GET /api/biblioteca/documentos/{id}/pdf contra PostgreSQL real: el permiso es el mismo predicado SQL que el listado
 * y el asistente, y "no existe" y "no te corresponde" son indistinguibles (404 con el mismo cuerpo).
 * Los PDF son los de demo, en backend/biblioteca-pdf (el directorio de trabajo de Maven es backend/).
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AsistenteConPgvector.class)
class PdfBibliotecaIT {

    private static final String PASE_DE_GUARDIA = "Protocolo de pase de guardia"; // Neurorehabilitación Adultos
    private static final String HIGIENE_DE_MANOS = "Protocolo de higiene de manos"; // todo el Centro
    private static final String VENCIDO = "Guardia de fin de semana 2025"; // Neurorehabilitación Adultos, venció
    private static final String INACTIVO = "Manual del sistema de turnos anterior"; // dado de baja

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private DocumentoRepository documentos;
    @Autowired private BibliotecaService biblioteca;
    @Autowired private UsuarioRepository usuarios;

    @Test
    void terapistaAbreElPdfDeSuSectorConLosEncabezadosSeguros() throws Exception {
        MvcResult r = pdf("terapista", id(PASE_DE_GUARDIA))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"protocolo-de-pase-de-guardia.pdf\""))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-store"))
                .andReturn();

        byte[] esperado = Files.readAllBytes(Path.of("biblioteca-pdf", "protocolo-de-pase-de-guardia.pdf"));
        assertThat(r.getResponse().getContentAsByteArray()).isEqualTo(esperado);
        assertThat(new String(esperado, 0, 5)).isEqualTo("%PDF-");
        assertThat(r.getResponse().getHeaderValues("X-Content-Type-Options")).hasSize(1);
        assertThat(r.getResponse().getHeaderValues(HttpHeaders.CACHE_CONTROL)).hasSize(1);
    }

    @Test
    void kinesioNoVeElDeNeuroYRecibeLoMismoQueSiNoExistiera() throws Exception {
        JsonNode ajeno = cuerpo(pdf("kinesio", id(PASE_DE_GUARDIA)).andExpect(status().isNotFound()));
        JsonNode inexistente = cuerpo(pdf("kinesio", 999_999).andExpect(status().isNotFound()));

        assertThat(ajeno.get("mensaje").asText()).isEqualTo(BibliotecaService.DOCUMENTO_NO_ENCONTRADO);
        assertThat(sinVariables(ajeno)).isEqualTo(sinVariables(inexistente));
    }

    @Test
    void unIdInexistenteEs404() throws Exception {
        pdf("direccion", 999_999).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje").value(BibliotecaService.DOCUMENTO_NO_ENCONTRADO));
    }

    @Test
    void unDocumentoVencidoOInactivoNoSeAbreNiParaDireccion() throws Exception {
        // Los dos archivos existen en la carpeta: el 404 sale del permiso en el SQL, no de que falte el PDF.
        assertThat(Path.of("biblioteca-pdf", "guardia-de-fin-de-semana-2025.pdf")).isRegularFile();
        assertThat(Path.of("biblioteca-pdf", "manual-del-sistema-de-turnos-anterior.pdf")).isRegularFile();

        pdf("terapista", id(VENCIDO)).andExpect(status().isNotFound());
        pdf("direccion", id(VENCIDO)).andExpect(status().isNotFound());
        pdf("direccion", id(INACTIVO)).andExpect(status().isNotFound());
    }

    @Test
    void direccionYCalidadAbrenLosDeCualquierSectorYTodosLosGenerales() throws Exception {
        pdf("direccion", id(PASE_DE_GUARDIA)).andExpect(status().isOk());
        pdf("comunicacion", id(PASE_DE_GUARDIA)).andExpect(status().isOk());
        pdf("maestranza", id(HIGIENE_DE_MANOS)).andExpect(status().isOk());
    }

    @Test
    void sinTokenEs401() throws Exception {
        mvc.perform(get(ruta(id(HIGIENE_DE_MANOS)))).andExpect(status().isUnauthorized());
    }

    @Test
    void unEnlaceExternoNoSeSirveYElListadoLoMarcaSinPdf() throws Exception {
        UsuarioAutenticado comunicacion = UsuarioAutenticado.de(usuarios.findByUsuarioIgnoreCase("comunicacion").orElseThrow());
        long externo = biblioteca.crear(new GuardarDocumentoRequest("Organigrama (enlace externo)", null,
                CategoriaDocumento.INSTITUCIONAL, "https://drive.google.com/ficticio", null, null, null), comunicacion).id();

        pdf("terapista", externo).andExpect(status().isNotFound());
        mvc.perform(get("/api/biblioteca").header(HttpHeaders.AUTHORIZATION, bearer("terapista")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + externo + ")].tienePdf").value(false))
                .andExpect(jsonPath("$[?(@.id == " + id(PASE_DE_GUARDIA) + ")].tienePdf").value(true));
    }

    // --- Ayudas ---

    private long id(String titulo) {
        return documentos.findAll().stream().filter(d -> d.getTitulo().equals(titulo)).findFirst().orElseThrow().getId();
    }

    private static String ruta(long id) {
        return "/api/biblioteca/documentos/" + id + "/pdf";
    }

    private ResultActions pdf(String usuario, long id) throws Exception {
        return mvc.perform(get(ruta(id)).header(HttpHeaders.AUTHORIZATION, bearer(usuario)));
    }

    private JsonNode cuerpo(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** El cuerpo de error sin lo que cambia en cada pedido (hora y ruta, que lleva el id pedido). */
    private static JsonNode sinVariables(JsonNode cuerpo) {
        com.fasterxml.jackson.databind.node.ObjectNode copia = cuerpo.deepCopy();
        copia.remove("timestamp");
        copia.remove("path");
        return copia;
    }

    private String bearer(String usuario) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("usuario", usuario, "password", DataSeeder.PASSWORD_DEMO))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("token").asText();
    }
}
