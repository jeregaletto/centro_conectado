package com.centroconectado.api.biblioteca.asistente.evals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;

/**
 * {@link ProveedorEmbeddings} que devuelve los vectores reales de Gemini guardados en {@link FixtureEmbeddings}, sin
 * red. Un texto que no está en el fixture no se inventa: se anota en {@link #faltantes()} y la llamada falla (el
 * indexador deja ese documento en ERROR y el test lo reporta con el comando para regenerar).
 */
public class EmbeddingsDeFixture implements ProveedorEmbeddings {

    private final FixtureEmbeddings fixture;
    private final Map<String, String> porClave = new HashMap<>();
    private final Set<String> faltantes = ConcurrentHashMap.newKeySet();

    public EmbeddingsDeFixture(FixtureEmbeddings fixture) {
        if (fixture.dimensiones() != DIMENSIONES) {
            throw new IllegalStateException("El fixture tiene " + fixture.dimensiones() + " dimensiones y la columna "
                    + DIMENSIONES + ". " + FixtureEmbeddings.REGENERAR);
        }
        this.fixture = fixture;
        fixture.fragmentos().forEach(f -> porClave.put(f.sha256(), f.vector()));
        fixture.consultas().forEach(c -> porClave.put(c.sha256(), c.vector()));
    }

    @Override
    public String modelo() {
        return fixture.modelo();
    }

    @Override
    public List<float[]> vectorizarDocumentos(String titulo, List<String> textos) {
        List<float[]> vectores = new ArrayList<>(textos.size());
        for (int i = 0; i < textos.size(); i++) {
            String base64 = porClave.get(FixtureEmbeddings.claveFragmento(titulo, textos.get(i)));
            if (base64 == null) {
                faltantes.add("fragmento " + i + " de \"" + titulo + "\"");
                throw new ProveedorIaException(ProveedorIaException.Motivo.RESPUESTA_INVALIDA);
            }
            vectores.add(fixture.decodificar(base64));
        }
        return vectores;
    }

    @Override
    public float[] vectorizarConsulta(String texto) {
        String base64 = porClave.get(FixtureEmbeddings.claveConsulta(texto));
        if (base64 == null) {
            faltantes.add("pregunta \"" + texto + "\"");
            throw new IllegalStateException("No hay vector para la pregunta \"" + texto + "\". "
                    + FixtureEmbeddings.REGENERAR);
        }
        return fixture.decodificar(base64);
    }

    /** Fecha en que se generaron los vectores. */
    public String generado() {
        return fixture.generado();
    }

    /** Textos que se pidieron y no estaban en el fixture. */
    public Set<String> faltantes() {
        return Set.copyOf(faltantes);
    }
}
