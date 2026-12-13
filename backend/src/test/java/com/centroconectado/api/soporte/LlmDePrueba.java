package com.centroconectado.api.soporte;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.centroconectado.api.ia.FragmentoDeContexto;
import com.centroconectado.api.ia.ProveedorLlm;
import com.centroconectado.api.ia.RespuestaLlm;

/**
 * Modelo de lenguaje falso: guarda cada llamada (pregunta y contexto recibido) para que los tests verifiquen
 * cuándo se lo llama y qué texto le llega. Por defecto responde citando el primer fragmento.
 */
public class LlmDePrueba implements ProveedorLlm {

    public record Llamada(String pregunta, List<FragmentoDeContexto> contexto) {
    }

    private final List<Llamada> llamadas = new CopyOnWriteArrayList<>();
    private volatile Function<List<FragmentoDeContexto>, RespuestaLlm> respuesta = LlmDePrueba::citarElPrimero;

    @Override
    public RespuestaLlm responder(String pregunta, List<FragmentoDeContexto> contexto) {
        llamadas.add(new Llamada(pregunta, List.copyOf(contexto)));
        return respuesta.apply(contexto);
    }

    public List<Llamada> llamadas() {
        return List.copyOf(llamadas);
    }

    /** A partir de ahora responde con esta función (hasta {@link #restablecer()}). */
    public void responderCon(Function<List<FragmentoDeContexto>, RespuestaLlm> nueva) {
        this.respuesta = nueva;
    }

    public void restablecer() {
        llamadas.clear();
        respuesta = LlmDePrueba::citarElPrimero;
    }

    public static RespuestaLlm citarElPrimero(List<FragmentoDeContexto> contexto) {
        return new RespuestaLlm(true, "Respuesta de prueba.", List.of(contexto.get(0).id()));
    }
}
