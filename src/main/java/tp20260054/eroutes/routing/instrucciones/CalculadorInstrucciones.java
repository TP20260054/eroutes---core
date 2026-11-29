package tp20260054.eroutes.routing.instrucciones;

import java.util.ArrayList;
import java.util.List;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.routing.dto.TramoRutaDto;

/**
 * Calcula las instrucciones de giro para una ruta a partir de sus tramos y coordenadas.
 * Sin dependencias de Spring: se puede usar en tests unitarios sin contexto.
 */
public final class CalculadorInstrucciones {

    /** Distancia mínima (m) hacia atrás/adelante para medir el rumbo evitando ruido. */
    private static final double VENTANA_RUMBO_M = 15.0;
    /** Maniobras separadas menos de esto (m) se fusionan. */
    private static final double FUSION_MIN_M = 15.0;
    /** Distancia mínima (m) para conservar un CONTINUAR cuando la calle cambia. */
    private static final double CONTINUAR_DISTANCIA_MIN_M = 300.0;
    /** Umbral de ángulo (grados) para clasificar giros. */
    private static final double ANG_LIGERO = 20.0;
    private static final double ANG_GIRO   = 60.0;
    private static final double ANG_FUERTE = 135.0;

    private CalculadorInstrucciones() {}

    /**
     * @param tramos       lista de TramoRutaDto con coordenadas en el sentido del recorrido
     * @param coordenadas  polilínea global de la ruta (concatenación sin duplicar puntos)
     * @param tiempoTotalS tiempo estimado total de la ruta en segundos
     * @param distanciaTotalM distancia total de la ruta en metros
     * @return lista de instrucciones listas para incluir en RutaDto
     */
    public static List<InstruccionDto> calcular(
            List<TramoRutaDto> tramos,
            List<Coordenada> coordenadas,
            double tiempoTotalS,
            double distanciaTotalM) {

        if (tramos == null || tramos.isEmpty() || coordenadas == null || coordenadas.size() < 2) {
            return List.of();
        }

        // Construir puntos de maniobra crudos (antes de fusión/filtrado)
        // Cada ManiobraCruda representa un punto de unión entre tramos consecutivos
        List<ManiobraCruda> crudas = new ArrayList<>();

        // ---- SALIDA: primer punto de la ruta ----
        Coordenada primerPunto = coordenadas.get(0);
        String calleInicial = tramos.get(0).nombre();
        double longitudPrimerTramo = tramos.get(0).longitudM();
        crudas.add(new ManiobraCruda(TipoInstruccion.SALIDA, calleInicial, primerPunto, 0,
                longitudPrimerTramo));

        // ---- Maniobras en uniones entre tramos ----
        // indiceCoord acumula el offset en coordenadas[]
        int indiceCoord = 0; // apunta al primer punto de la polilínea del tramo actual
        for (int t = 0; t < tramos.size() - 1; t++) {
            TramoRutaDto actual  = tramos.get(t);
            TramoRutaDto siguiente = tramos.get(t + 1);

            // Avanzar indiceCoord hasta el primer punto del tramo actual
            // (el primer tramo empieza en 0; los siguientes comparten el último del anterior)
            int puntosActual = actual.coordenadas().size();
            int puntosEnPolilinea = (t == 0) ? puntosActual : puntosActual - 1;
            // índice del punto de unión en coordenadas[]:
            int idxUnion = indiceCoord + puntosEnPolilinea - 1;

            // Rumbo salida del tramo anterior: últimos ~15 m antes del punto de unión
            double rumboDe = rumboDesdeFinal(actual.coordenadas(), VENTANA_RUMBO_M);
            // Rumbo entrada del tramo siguiente: primeros ~15 m desde el punto de unión
            double rumboA  = rumboDesdeInicio(siguiente.coordenadas(), VENTANA_RUMBO_M);

            double delta = normalizarAngulo(rumboA - rumboDe);
            TipoInstruccion tipo = clasificarAngulo(delta);

            Coordenada puntoUnion = coordenadas.get(Math.min(idxUnion, coordenadas.size() - 1));
            String calleDestino = siguiente.nombre();

            crudas.add(new ManiobraCruda(tipo, calleDestino, puntoUnion, idxUnion,
                    siguiente.longitudM()));

            indiceCoord += puntosEnPolilinea;
        }

        // ---- LLEGADA: último punto ----
        int idxUltimo = coordenadas.size() - 1;
        Coordenada ultimoPunto = coordenadas.get(idxUltimo);
        crudas.add(new ManiobraCruda(TipoInstruccion.LLEGADA, null, ultimoPunto, idxUltimo, 0));

        // ---- Fusionar maniobras muy cercanas (< 15 m) ----
        List<ManiobraCruda> fusionadas = fusionarCercanas(crudas, tramos);

        // ---- Filtrar CONTINUAR redundantes ----
        List<ManiobraCruda> filtradas = filtrarContinuar(fusionadas);

        // ---- Construir InstruccionDto con distancias/tiempos definitivos ----
        return construirInstrucciones(filtradas, tiempoTotalS, distanciaTotalM);
    }

    // -------------------------------------------------------------------------
    // Rumbo
    // -------------------------------------------------------------------------

    /** Rumbo (°N CW) saliendo del final de una secuencia de coordenadas. */
    static double rumboDesdeFinal(List<Coordenada> pts, double ventanaM) {
        if (pts == null || pts.size() < 2) return 0.0;
        int n = pts.size();
        double acum = 0;
        for (int i = n - 1; i > 0; i--) {
            Coordenada a = pts.get(i - 1), b = pts.get(i);
            double d = haversine(a.lat(), a.lng(), b.lat(), b.lng());
            acum += d;
            if (acum >= ventanaM) {
                return rumbo(a.lat(), a.lng(), b.lat(), b.lng());
            }
        }
        // Si la secuencia es más corta que la ventana, usa los extremos
        return rumbo(pts.get(0).lat(), pts.get(0).lng(),
                     pts.get(n - 1).lat(), pts.get(n - 1).lng());
    }

    /** Rumbo (°N CW) entrando al inicio de una secuencia de coordenadas. */
    static double rumboDesdeInicio(List<Coordenada> pts, double ventanaM) {
        if (pts == null || pts.size() < 2) return 0.0;
        int n = pts.size();
        double acum = 0;
        for (int i = 0; i < n - 1; i++) {
            Coordenada a = pts.get(i), b = pts.get(i + 1);
            double d = haversine(a.lat(), a.lng(), b.lat(), b.lng());
            acum += d;
            if (acum >= ventanaM) {
                return rumbo(a.lat(), a.lng(), b.lat(), b.lng());
            }
        }
        return rumbo(pts.get(0).lat(), pts.get(0).lng(),
                     pts.get(n - 1).lat(), pts.get(n - 1).lng());
    }

    /** Rumbo en grados desde (lat1,lng1) a (lat2,lng2). */
    static double rumbo(double lat1, double lng1, double lat2, double lng2) {
        double dLng = Math.toRadians(lng2 - lng1);
        double phi1 = Math.toRadians(lat1), phi2 = Math.toRadians(lat2);
        double y = Math.sin(dLng) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                 - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLng);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /** Normaliza la diferencia de ángulos a [-180, 180]. Positivo = derecha. */
    static double normalizarAngulo(double delta) {
        delta = delta % 360;
        if (delta > 180)  delta -= 360;
        if (delta < -180) delta += 360;
        return delta;
    }

    public static TipoInstruccion clasificarAngulo(double delta) {
        double abs = Math.abs(delta);
        if (abs < ANG_LIGERO)  return TipoInstruccion.CONTINUAR;
        if (abs < ANG_GIRO)    return delta > 0 ? TipoInstruccion.GIRO_LIGERO_DERECHA
                                               : TipoInstruccion.GIRO_LIGERO_IZQUIERDA;
        if (abs < ANG_FUERTE)  return delta > 0 ? TipoInstruccion.GIRO_DERECHA
                                               : TipoInstruccion.GIRO_IZQUIERDA;
        return TipoInstruccion.RETORNO;
    }

    // -------------------------------------------------------------------------
    // Fusión de maniobras cercanas
    // -------------------------------------------------------------------------

    private static List<ManiobraCruda> fusionarCercanas(
            List<ManiobraCruda> crudas, List<TramoRutaDto> tramos) {

        if (crudas.size() <= 2) return new ArrayList<>(crudas);

        // Calculamos distancias acumuladas desde el inicio para cada maniobra
        // índice 0 = SALIDA en coordenada 0 → distAcum = 0
        // índice i = distancia total recorrida hasta la maniobra i
        double[] distAcum = new double[crudas.size()];
        double acum = 0;
        // La maniobra i ocurre al final del tramo (i-1) [excepto SALIDA]
        // usamos longitudM de los tramos para la acumulación
        for (int i = 1; i < crudas.size(); i++) {
            if (i - 1 < tramos.size()) {
                acum += tramos.get(i - 1).longitudM();
            }
            distAcum[i] = acum;
        }

        List<ManiobraCruda> resultado = new ArrayList<>();
        boolean[] omitir = new boolean[crudas.size()];

        for (int i = 1; i < crudas.size() - 1; i++) {
            if (omitir[i]) continue;
            // Mirar hacia adelante
            for (int j = i + 1; j < crudas.size() - 1; j++) {
                if (distAcum[j] - distAcum[i] < FUSION_MIN_M) {
                    // Fusionar: conservar la más fuerte (mayor prioridad)
                    if (prioridad(crudas.get(j).tipo()) > prioridad(crudas.get(i).tipo())) {
                        omitir[i] = true;
                    } else {
                        omitir[j] = true;
                    }
                } else {
                    break;
                }
            }
        }

        for (int i = 0; i < crudas.size(); i++) {
            if (!omitir[i]) resultado.add(crudas.get(i));
        }
        return resultado;
    }

    private static int prioridad(TipoInstruccion t) {
        return switch (t) {
            case RETORNO              -> 7;
            case GIRO_IZQUIERDA,
                 GIRO_DERECHA        -> 6;
            case GIRO_LIGERO_IZQUIERDA,
                 GIRO_LIGERO_DERECHA -> 5;
            case LLEGADA             -> 4;
            case SALIDA              -> 3;
            case CONTINUAR           -> 1;
        };
    }

    // -------------------------------------------------------------------------
    // Filtrado de CONTINUAR redundantes
    // -------------------------------------------------------------------------

    private static List<ManiobraCruda> filtrarContinuar(List<ManiobraCruda> lista) {
        // Calcula distancias entre maniobras consecutivas
        List<ManiobraCruda> resultado = new ArrayList<>();

        for (int i = 0; i < lista.size(); i++) {
            ManiobraCruda actual = lista.get(i);

            if (actual.tipo() != TipoInstruccion.CONTINUAR) {
                resultado.add(actual);
                continue;
            }

            // Es CONTINUAR: conservar solo si la calle cambia Y la distancia a
            // la siguiente maniobra supera CONTINUAR_DISTANCIA_MIN_M
            ManiobraCruda anterior = resultado.isEmpty() ? null : resultado.get(resultado.size() - 1);
            String calleAnterior = anterior != null ? anterior.calle() : null;
            boolean calleDistinta = !nombreIgual(actual.calle(), calleAnterior);

            // Calcular distancia hasta la siguiente maniobra no-CONTINUAR
            double distHastaSig = distanciaHastaSiguienteManiobra(lista, i);

            if (calleDistinta && distHastaSig >= CONTINUAR_DISTANCIA_MIN_M) {
                resultado.add(actual);
            }
            // Si CONTINUARs consecutivos: solo conservar el primero (ya queda en resultado)
        }
        return resultado;
    }

    private static double distanciaHastaSiguienteManiobra(List<ManiobraCruda> lista, int desde) {
        // Suma longitudes parciales — usamos distanciaSig de cada ManiobraCruda
        double acum = 0;
        for (int i = desde; i < lista.size() - 1; i++) {
            acum += lista.get(i).longitudSig();
            if (lista.get(i + 1).tipo() != TipoInstruccion.CONTINUAR) return acum;
        }
        return acum;
    }

    private static boolean nombreIgual(String a, String b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.equalsIgnoreCase(b);
    }

    // -------------------------------------------------------------------------
    // Construcción final de InstruccionDto
    // -------------------------------------------------------------------------

    private static List<InstruccionDto> construirInstrucciones(
            List<ManiobraCruda> filtradas,
            double tiempoTotalS,
            double distanciaTotalM) {

        List<InstruccionDto> resultado = new ArrayList<>();

        // Calcula distanciaM de cada instrucción como suma hasta la siguiente
        for (int i = 0; i < filtradas.size(); i++) {
            ManiobraCruda m = filtradas.get(i);

            // distanciaM = distancia desde esta instrucción hasta la siguiente
            double distM;
            if (i < filtradas.size() - 1) {
                // Suma longitudSig de las maniobras entre i e i+1
                // Para simplificar, usamos la suma directa de longitudSig
                distM = m.longitudSig();
                // Si hay maniobras intermedias eliminadas, sumamos sus longitudSig
                // Pero como ya están filtradas, longitudSig de m llega hasta la siguiente
                // entrada en la lista → tomamos la distancia entre puntos de la polilínea
                // vía los índices, o simplemente la longitudSig registrada.
            } else {
                distM = 0;
            }

            double tiempoS = distanciaTotalM > 0
                    ? tiempoTotalS * (distM / distanciaTotalM)
                    : 0;

            resultado.add(new InstruccionDto(
                    i,
                    m.tipo(),
                    m.calle(),
                    Math.round(distM * 10.0) / 10.0,
                    Math.round(tiempoS * 10.0) / 10.0,
                    m.punto(),
                    m.indiceCoordenada()));
        }

        return resultado;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    static double haversine(double lat1, double lng1, double lat2, double lng2) {
        final double R = 6_371_000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    // -------------------------------------------------------------------------
    // Dato intermedio (paquete-privado para tests)
    // -------------------------------------------------------------------------

    record ManiobraCruda(
            TipoInstruccion tipo,
            String calle,
            Coordenada punto,
            int indiceCoordenada,
            double longitudSig) {}
}
