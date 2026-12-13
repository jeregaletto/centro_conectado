package com.centroconectado.api.biblioteca.ingesta;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.centroconectado.api.config.AppProperties;

/**
 * Parte el texto de un documento en fragmentos de hasta {@code tamano} caracteres con {@code solapamiento}
 * caracteres repetidos entre fragmentos consecutivos.
 * <ul>
 *   <li>Respeta líneas y oraciones: arma los fragmentos con oraciones enteras, así no corta ideas ni palabras.</li>
 *   <li>El solapamiento son las últimas oraciones del fragmento anterior: una respuesta que cae justo en el
 *       borde entre dos fragmentos aparece completa en alguno de los dos.</li>
 *   <li>Una oración más larga que el tamaño se parte por palabras (y una "palabra" gigante, por caracteres).</li>
 *   <li>Determinista: el mismo texto da siempre los mismos fragmentos.</li>
 * </ul>
 */
@Component
public class Fragmentador {

    private static final Pattern FIN_DE_ORACION = Pattern.compile("(?<=[.!?…;:])\\s+");
    private static final Pattern ESPACIOS = Pattern.compile("[\\t\\x0B\\f\\u00A0 ]+");
    private static final Pattern BLANCOS = Pattern.compile("\\s+");

    private final int tamano;
    private final int solapamiento;

    @Autowired
    public Fragmentador(AppProperties props) {
        this(props.asistente().fragmentos().tamano(), props.asistente().fragmentos().solapamiento());
    }

    public Fragmentador(int tamano, int solapamiento) {
        if (tamano < 100) {
            throw new IllegalArgumentException("El tamaño de fragmento tiene que ser de al menos 100 caracteres");
        }
        if (solapamiento < 0 || solapamiento > tamano / 2) {
            throw new IllegalArgumentException("El solapamiento tiene que estar entre 0 y la mitad del tamaño");
        }
        this.tamano = tamano;
        this.solapamiento = solapamiento;
    }

    public List<String> fragmentar(String texto) {
        List<String> fragmentos = new ArrayList<>();
        List<Unidad> actual = new ArrayList<>();
        int nuevas = 0;
        for (Unidad u : unidades(texto)) {
            if (nuevas > 0 && largo(actual) + 1 + u.texto().length() > tamano) {
                fragmentos.add(unir(actual));
                actual = cola(actual);
                nuevas = 0;
                // Si con el solapamiento la unidad nueva no entra, se resigna solapamiento (nunca tamaño).
                while (!actual.isEmpty() && largo(actual) + 1 + u.texto().length() > tamano) {
                    actual.remove(0);
                }
            }
            actual.add(u);
            nuevas++;
        }
        if (nuevas > 0) {
            fragmentos.add(unir(actual));
        }
        return fragmentos;
    }

    /** Oración (o trozo de oración larga) y si empieza una línea nueva en el original. */
    private record Unidad(String texto, boolean iniciaLinea) {
    }

    private List<Unidad> unidades(String texto) {
        List<Unidad> unidades = new ArrayList<>();
        if (texto == null) {
            return unidades;
        }
        for (String linea : texto.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String limpia = ESPACIOS.matcher(linea).replaceAll(" ").strip();
            boolean primera = true;
            for (String oracion : FIN_DE_ORACION.split(limpia)) {
                String o = oracion.strip();
                if (o.isEmpty()) {
                    continue;
                }
                for (String parte : partirLarga(o)) {
                    unidades.add(new Unidad(parte, primera));
                    primera = false;
                }
            }
        }
        return unidades;
    }

    /** Parte por palabras una oración que no entra en un fragmento. */
    private List<String> partirLarga(String oracion) {
        if (oracion.length() <= tamano) {
            return List.of(oracion);
        }
        List<String> partes = new ArrayList<>();
        StringBuilder parte = new StringBuilder();
        for (String palabra : BLANCOS.split(oracion)) {
            for (String trozo : partirPalabra(palabra)) {
                if (!parte.isEmpty() && parte.length() + 1 + trozo.length() > tamano) {
                    partes.add(parte.toString());
                    parte.setLength(0);
                }
                if (!parte.isEmpty()) {
                    parte.append(' ');
                }
                parte.append(trozo);
            }
        }
        if (!parte.isEmpty()) {
            partes.add(parte.toString());
        }
        return partes;
    }

    private List<String> partirPalabra(String palabra) {
        if (palabra.length() <= tamano) {
            return List.of(palabra);
        }
        List<String> trozos = new ArrayList<>();
        for (int i = 0; i < palabra.length(); i += tamano) {
            trozos.add(palabra.substring(i, Math.min(palabra.length(), i + tamano)));
        }
        return trozos;
    }

    /** Últimas unidades del fragmento que suman como máximo {@code solapamiento} caracteres. */
    private List<Unidad> cola(List<Unidad> fragmento) {
        List<Unidad> cola = new ArrayList<>();
        int largo = 0;
        for (int i = fragmento.size() - 1; i >= 0; i--) {
            Unidad u = fragmento.get(i);
            int nuevo = largo == 0 ? u.texto().length() : largo + 1 + u.texto().length();
            if (nuevo > solapamiento) {
                break;
            }
            cola.add(0, u);
            largo = nuevo;
        }
        return cola;
    }

    private static int largo(List<Unidad> unidades) {
        if (unidades.isEmpty()) {
            return -1; // así "largo + 1 + x" da x para un fragmento vacío
        }
        int largo = 0;
        for (Unidad u : unidades) {
            largo += u.texto().length();
        }
        return largo + unidades.size() - 1;
    }

    private static String unir(List<Unidad> unidades) {
        StringBuilder sb = new StringBuilder();
        for (Unidad u : unidades) {
            if (!sb.isEmpty()) {
                sb.append(u.iniciaLinea() ? '\n' : ' ');
            }
            sb.append(u.texto());
        }
        return sb.toString();
    }
}
