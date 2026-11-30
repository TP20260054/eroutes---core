package tp20260054.eroutes.routing.instrucciones;

import java.util.ArrayList;
import java.util.List;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.routing.dto.TramoRutaDto;

/**
 * Calcula las instrucciones de giro operando sobre la polilínea global de la ruta.
 *
 * <p>Algoritmo:
 * <ol>
 *   <li>Rumbo de cada segmento de la polilínea (los segmentos de longitud ~0 heredan el
 *       rumbo del anterior) y cambio de rumbo con signo en cada vértice interior
 *       (+ = derecha, − = izquierda).
 *   <li>Agrupa los cambios de rumbo dentro de una ventana de {@value #VENTANA_GRUPO_M} m a lo
 *       largo de la ruta, <strong>sumando</strong> sus ángulos con signo (dos curvas de 45°
 *       seguidas son un giro de 90°; un zigzag +30°/−30° se anula).
 *   <li>Fusiona grupos cuyos puntos de maniobra queden a menos de {@value #FUSION_M} m,
 *       sumando también sus ángulos.
 *   <li>Clasifica el ángulo total (&lt; 20° continuar; 20–60° giro ligero; 60–135° giro;
 *       &gt; 135° retorno). Los grupos de menos de 20° no generan maniobra.
 *   <li>Omite los giros ligeros de menos de {@value #OMITIR_LIGERO_MAX}° dentro de la misma
 *       calle (dos tramos sin nombre cuentan como la misma calle).
 *   <li>Añade SALIDA (primer punto, calle del primer tramo) y LLEGADA (último punto) y
 *       descarta los giros a menos de {@value #FUSION_M} m de ellas.
 *   <li>Emite CONTINUAR solo donde la calle cambia de nombre y la distancia hasta la
 *       siguiente maniobra supera {@value #CONTINUAR_MIN_M} m (no se anuncian nombres que
 *       duran menos de {@value #FUSION_M} m ni la vuelta a la calle ya anunciada).
 *   <li>{@code siguienteTipo} = tipo de la siguiente maniobra si está a menos de
 *       {@value #SIGUIENTE_TIPO_M} m; null en otro caso.
 * </ol>
 *
 * <p>Distancias: la longitud geométrica de la polilínea se escala a {@code distanciaTotalM}
 * (la distancia oficial de la ruta), y {@code distanciaM}/{@code tiempoS} se obtienen como
 * diferencias de posiciones acumuladas redondeadas a 0,1, de modo que su suma es exactamente
 * la distancia (y el tiempo) total de la ruta.
 */
public final class CalculadorInstrucciones {

    // ---- Configuración ----
    static final double VENTANA_GRUPO_M    = 30.0;  // ventana para agrupar cambios de rumbo
    static final double FUSION_M           = 15.0;  // dos maniobras nunca quedan a menos de esto
    static final double OMITIR_LIGERO_MAX  = 35.0;  // giro ligero en misma calle → omitir
    static final double CONTINUAR_MIN_M    = 300.0; // CONTINUAR solo si la siguiente está más lejos
    static final double SIGUIENTE_TIPO_M   = 30.0;  // umbral para rellenar siguienteTipo
    static final double MIN_CAMBIO_VERTICE = 3.0;   // cambios menores se consideran ruido de digitalización
    static final double SEGMENTO_MIN_M     = 0.05;  // segmentos más cortos no definen rumbo
    static final double ANG_LIGERO = 20.0;
    static final double ANG_GIRO   = 60.0;
    static final double ANG_FUERTE = 135.0;

    private CalculadorInstrucciones() {}

    private record Cambio(int idx, double delta) {}

    /** Grupo de cambios de rumbo: vértices [primero, ultimo], vértice representativo y ángulo total. */
    private record Grupo(int primero, int ultimo, int rep, double maxAbs, double suma) {}

    private record Maniobra(TipoInstruccion tipo, String calle, int idx) {}

    /**
     * @param tramos          lista de {@link TramoRutaDto} en sentido del recorrido
     * @param coordenadas     polilínea global de la ruta
     * @param tiempoTotalS    tiempo total estimado en segundos
     * @param distanciaTotalM distancia total en metros
     */
    public static List<InstruccionDto> calcular(
            List<TramoRutaDto> tramos,
            List<Coordenada> coordenadas,
            double tiempoTotalS,
            double distanciaTotalM) {

        if (tramos == null || tramos.isEmpty() || coordenadas == null || coordenadas.size() < 2) {
            return List.of();
        }

        int n = coordenadas.size();
        String[] calleSeg = callesPorSegmento(tramos, n - 1);

        // ---- Longitud de segmentos, distancias acumuladas (escaladas a distanciaTotalM) ----
        double[] largoSeg = new double[n - 1];
        double geom = 0.0;
        for (int s = 0; s < n - 1; s++) {
            largoSeg[s] = haversine(coordenadas.get(s).lat(), coordenadas.get(s).lng(),
                    coordenadas.get(s + 1).lat(), coordenadas.get(s + 1).lng());
            geom += largoSeg[s];
        }
        double total = distanciaTotalM > 0 ? distanciaTotalM : geom;
        double escala = geom > 0 ? total / geom : 0.0;
        double[] dist = new double[n];
        for (int i = 1; i < n; i++) dist[i] = dist[i - 1] + largoSeg[i - 1] * escala;
        dist[n - 1] = total; // exacto: la suma de distanciaM debe igualar la distancia de la ruta

        // ---- Rumbo por segmento y cambio de rumbo en cada vértice interior ----
        double[] rumboSeg = rumbosPorSegmento(coordenadas, largoSeg);
        List<Cambio> cambios = new ArrayList<>();
        for (int i = 1; i < n - 1; i++) {
            double delta = normalizarAngulo(rumboSeg[i] - rumboSeg[i - 1]);
            if (Math.abs(delta) >= MIN_CAMBIO_VERTICE) cambios.add(new Cambio(i, delta));
        }

        // ---- Agrupar en ventanas de 30 m sumando ángulos con signo ----
        List<Grupo> grupos = new ArrayList<>();
        int k = 0;
        while (k < cambios.size()) {
            Cambio a = cambios.get(k);
            double suma = 0.0, maxAbs = -1.0;
            int rep = a.idx(), ultimo = a.idx();
            int j = k;
            while (j < cambios.size()
                    && dist[cambios.get(j).idx()] - dist[a.idx()] <= VENTANA_GRUPO_M) {
                Cambio c = cambios.get(j);
                suma += c.delta();
                if (Math.abs(c.delta()) > maxAbs) { maxAbs = Math.abs(c.delta()); rep = c.idx(); }
                ultimo = c.idx();
                j++;
            }
            grupos.add(new Grupo(a.idx(), ultimo, rep, maxAbs, suma));
            k = j;
        }

        // ---- Fusionar grupos cuyos puntos de maniobra están a menos de 15 m ----
        List<Grupo> fusionados = new ArrayList<>();
        for (Grupo g : grupos) {
            if (!fusionados.isEmpty()) {
                Grupo p = fusionados.get(fusionados.size() - 1);
                if (dist[g.rep()] - dist[p.rep()] < FUSION_M) {
                    boolean gMayor = g.maxAbs() > p.maxAbs();
                    fusionados.set(fusionados.size() - 1, new Grupo(
                            p.primero(), g.ultimo(),
                            gMayor ? g.rep() : p.rep(),
                            Math.max(p.maxAbs(), g.maxAbs()),
                            p.suma() + g.suma()));
                    continue;
                }
            }
            fusionados.add(g);
        }

        // ---- Clasificar y filtrar giros ----
        List<Maniobra> giros = new ArrayList<>();
        List<Grupo> gruposEmitidos = new ArrayList<>();
        for (Grupo g : fusionados) {
            TipoInstruccion tipo = clasificarAngulo(g.suma());
            if (tipo == TipoInstruccion.CONTINUAR) continue;
            String calleAntes = calleSeg[g.primero() - 1];
            String calleDespues = calleSeg[g.ultimo()];
            boolean ligero = tipo == TipoInstruccion.GIRO_LIGERO_DERECHA
                    || tipo == TipoInstruccion.GIRO_LIGERO_IZQUIERDA;
            if (ligero && Math.abs(g.suma()) < OMITIR_LIGERO_MAX
                    && nombreIgual(calleAntes, calleDespues)) {
                continue;
            }
            // Un giro a menos de 15 m de la salida o de la llegada se funde con ellas
            if (dist[g.rep()] < FUSION_M || dist[n - 1] - dist[g.rep()] < FUSION_M) continue;
            giros.add(new Maniobra(tipo, calleDespues, g.rep()));
            gruposEmitidos.add(g);
        }

        // ---- Secuencia base: SALIDA, giros, LLEGADA ----
        List<Maniobra> base = new ArrayList<>();
        base.add(new Maniobra(TipoInstruccion.SALIDA, tramos.get(0).nombre(), 0));
        base.addAll(giros);
        base.add(new Maniobra(TipoInstruccion.LLEGADA, null, n - 1));

        // ---- Insertar CONTINUAR por cambio de nombre en tramos largos ----
        List<Maniobra> todas = new ArrayList<>();
        for (int b = 0; b < base.size() - 1; b++) {
            Maniobra actual = base.get(b);
            Maniobra siguiente = base.get(b + 1);
            todas.add(actual);
            String calleAnunciada = actual.tipo() == TipoInstruccion.SALIDA
                    ? calleSeg[0] : actual.calle();
            double posAnterior = dist[actual.idx()];
            boolean anteriorEsContinuar = false;
            int desde = actual.idx() + 1;
            if (b > 0) desde = Math.max(desde, gruposEmitidos.get(b - 1).ultimo() + 1);
            for (int i = desde; i < siguiente.idx(); i++) {
                if (nombreIgual(calleSeg[i - 1], calleSeg[i])) continue;
                if (nombreIgual(calleSeg[i], calleAnunciada)) continue;
                // Un nombre que dura menos de 15 m (puente, conector) no se anuncia
                int finNombre = i;
                while (finNombre < siguiente.idx() && nombreIgual(calleSeg[finNombre], calleSeg[i])) finNombre++;
                if (dist[finNombre] - dist[i] < FUSION_M) continue;
                double hastaSiguiente = dist[siguiente.idx()] - dist[i];
                double desdeAnterior = dist[i] - posAnterior;
                boolean separado = anteriorEsContinuar
                        ? desdeAnterior > CONTINUAR_MIN_M
                        : desdeAnterior >= FUSION_M;
                if (hastaSiguiente > CONTINUAR_MIN_M && separado) {
                    todas.add(new Maniobra(TipoInstruccion.CONTINUAR, calleSeg[i], i));
                    calleAnunciada = calleSeg[i];
                    posAnterior = dist[i];
                    anteriorEsContinuar = true;
                }
            }
        }
        todas.add(base.get(base.size() - 1));

        // ---- Construir InstruccionDto (diferencias de posiciones redondeadas a 0,1) ----
        long totalDecimas = Math.round(dist[n - 1] * 10.0);
        long tiempoDecimas = Math.round(tiempoTotalS * 10.0);
        long[] posDecimas = new long[todas.size()];
        long[] tDecimas = new long[todas.size()];
        for (int i = 0; i < todas.size(); i++) {
            int idx = todas.get(i).idx();
            posDecimas[i] = idx == n - 1 ? totalDecimas : Math.round(dist[idx] * 10.0);
            tDecimas[i] = totalDecimas > 0
                    ? Math.round(tiempoDecimas * ((double) posDecimas[i] / totalDecimas))
                    : (idx == n - 1 ? tiempoDecimas : 0);
        }

        List<InstruccionDto> resultado = new ArrayList<>(todas.size());
        for (int i = 0; i < todas.size(); i++) {
            Maniobra m = todas.get(i);
            boolean ultima = i == todas.size() - 1;
            double distM = ultima ? 0.0 : (posDecimas[i + 1] - posDecimas[i]) / 10.0;
            double tiempoS = ultima ? 0.0 : (tDecimas[i + 1] - tDecimas[i]) / 10.0;
            TipoInstruccion sig = !ultima && distM < SIGUIENTE_TIPO_M
                    ? todas.get(i + 1).tipo() : null;
            resultado.add(new InstruccionDto(
                    i, m.tipo(), m.calle(), distM, tiempoS,
                    coordenadas.get(m.idx()), m.idx(), sig));
        }
        return resultado;
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /**
     * Nombre de calle de cada segmento de la polilínea global ({@code s} une los puntos
     * {@code s} y {@code s+1}). La polilínea comparte el punto de unión entre tramos, así que
     * el tramo {@code t} aporta {@code coordenadas().size() - 1} segmentos.
     */
    private static String[] callesPorSegmento(List<TramoRutaDto> tramos, int nSegmentos) {
        String[] mapa = new String[nSegmentos];
        int s = 0;
        for (TramoRutaDto t : tramos) {
            int segs = t.coordenadas() == null ? 0 : Math.max(0, t.coordenadas().size() - 1);
            for (int i = 0; i < segs && s < nSegmentos; i++) mapa[s++] = normalizarNombre(t.nombre());
        }
        String ultimo = normalizarNombre(tramos.get(tramos.size() - 1).nombre());
        for (; s < nSegmentos; s++) mapa[s] = s > 0 ? mapa[s - 1] : ultimo;
        return mapa;
    }

    /** Rumbo de cada segmento; los segmentos de longitud ~0 heredan el del segmento vecino. */
    private static double[] rumbosPorSegmento(List<Coordenada> pts, double[] largoSeg) {
        int m = largoSeg.length;
        double[] r = new double[m];
        boolean[] definido = new boolean[m];
        int primeroDefinido = -1;
        for (int s = 0; s < m; s++) {
            if (largoSeg[s] >= SEGMENTO_MIN_M) {
                r[s] = rumbo(pts.get(s).lat(), pts.get(s).lng(),
                        pts.get(s + 1).lat(), pts.get(s + 1).lng());
                definido[s] = true;
                if (primeroDefinido < 0) primeroDefinido = s;
            }
        }
        if (primeroDefinido < 0) return r; // todos los puntos coinciden
        for (int s = 0; s < primeroDefinido; s++) r[s] = r[primeroDefinido];
        for (int s = primeroDefinido + 1; s < m; s++) if (!definido[s]) r[s] = r[s - 1];
        return r;
    }

    /**
     * Rumbo desde el punto {@code idx} mirando en dirección {@code dir} (+1 adelante, -1 atrás)
     * hasta acumular {@code ventanaM} metros de distancia.
     */
    public static double rumboDesdePunto(List<Coordenada> pts, int idx, int dir,
                                   double[] distAcum, double ventanaM) {
        int n = pts.size();
        int ultimo = idx; // último punto alcanzado en la dirección dada
        for (int steps = 1; steps < n; steps++) {
            int next = idx + dir * steps;
            if (next < 0 || next >= n) break;
            ultimo = next;
            double d = Math.abs(distAcum[next] - distAcum[idx]);
            if (d >= ventanaM) break;
        }
        if (ultimo == idx) return 0.0;
        if (dir > 0) return rumbo(pts.get(idx).lat(), pts.get(idx).lng(),
                                  pts.get(ultimo).lat(), pts.get(ultimo).lng());
        else         return rumbo(pts.get(ultimo).lat(), pts.get(ultimo).lng(),
                                  pts.get(idx).lat(), pts.get(idx).lng());
    }

    // ---- Rumbo y ángulos ----

    /** &lt; 20° continuar; 20–60° giro ligero; 60–135° giro; &gt; 135° retorno. */
    public static TipoInstruccion clasificarAngulo(double delta) {
        double abs = Math.abs(delta);
        if (abs < ANG_LIGERO)   return TipoInstruccion.CONTINUAR;
        if (abs < ANG_GIRO)     return delta > 0 ? TipoInstruccion.GIRO_LIGERO_DERECHA
                                                 : TipoInstruccion.GIRO_LIGERO_IZQUIERDA;
        if (abs <= ANG_FUERTE)  return delta > 0 ? TipoInstruccion.GIRO_DERECHA
                                                 : TipoInstruccion.GIRO_IZQUIERDA;
        return TipoInstruccion.RETORNO;
    }

    static double rumbo(double lat1, double lng1, double lat2, double lng2) {
        double dLng = Math.toRadians(lng2 - lng1);
        double phi1 = Math.toRadians(lat1), phi2 = Math.toRadians(lat2);
        double y = Math.sin(dLng) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                 - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLng);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    public static double normalizarAngulo(double delta) {
        delta = delta % 360;
        if (delta > 180)  delta -= 360;
        if (delta < -180) delta += 360;
        return delta;
    }

    /** Compara nombres sin distinguir mayúsculas ni espacios; null y vacío son "sin nombre". */
    static boolean nombreIgual(String a, String b) {
        String x = normalizarNombre(a), y = normalizarNombre(b);
        if (x == null && y == null) return true;
        if (x == null || y == null) return false;
        return x.equalsIgnoreCase(y);
    }

    private static String normalizarNombre(String nombre) {
        if (nombre == null) return null;
        String t = nombre.trim();
        return t.isEmpty() ? null : t;
    }

    public static double haversine(double lat1, double lng1, double lat2, double lng2) {
        final double R = 6_371_000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    // ---- Helpers legacy (para tests que usan las firmas anteriores) ----

    /** @deprecated Usar la variante con polilínea global. */
    @Deprecated
    static double rumboDesdeFinal(List<Coordenada> pts, double ventanaM) {
        if (pts == null || pts.size() < 2) return 0.0;
        int n = pts.size();
        double acum = 0;
        for (int i = n - 1; i > 0; i--) {
            acum += haversine(pts.get(i-1).lat(), pts.get(i-1).lng(),
                              pts.get(i).lat(),   pts.get(i).lng());
            if (acum >= ventanaM)
                return rumbo(pts.get(i-1).lat(), pts.get(i-1).lng(),
                             pts.get(i).lat(),   pts.get(i).lng());
        }
        return rumbo(pts.get(0).lat(), pts.get(0).lng(),
                     pts.get(n-1).lat(), pts.get(n-1).lng());
    }

    /** @deprecated Usar la variante con polilínea global. */
    @Deprecated
    static double rumboDesdeInicio(List<Coordenada> pts, double ventanaM) {
        if (pts == null || pts.size() < 2) return 0.0;
        int n = pts.size();
        double acum = 0;
        for (int i = 0; i < n - 1; i++) {
            acum += haversine(pts.get(i).lat(), pts.get(i).lng(),
                              pts.get(i+1).lat(), pts.get(i+1).lng());
            if (acum >= ventanaM)
                return rumbo(pts.get(i).lat(), pts.get(i).lng(),
                             pts.get(i+1).lat(), pts.get(i+1).lng());
        }
        return rumbo(pts.get(0).lat(), pts.get(0).lng(),
                     pts.get(n-1).lat(), pts.get(n-1).lng());
    }
}
