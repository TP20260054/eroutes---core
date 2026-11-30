package tp20260054.eroutes.recalculo;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.routing.instrucciones.InstruccionDto;

/**
 * Calcula el progreso en tiempo real a partir de la posición proyectada
 * sobre la polilínea de la ruta vigente en la sesión.
 *
 * <p>La proyección se realiza directamente sobre los {@code coordenadas} de la ruta
 * (no sobre las aristas del grafo), de modo que {@code distanciaRestanteM} y
 * {@code indiceInstruccion} son coherentes con la geometría que ve el cliente.
 */
@Service
public class ProgresoService {

    private static final double R_METROS = 6_371_000.0;

    /**
     * Calcula el progreso o devuelve empty si no hay sesión/ruta activa.
     *
     * @param sesion          sesión vigente (con estado de desvío ya actualizado)
     * @param desvioInstante  true si distanciaARuta supera el umbral en esta muestra
     * @param distanciaARuta  distancia en metros al segmento más cercano de la polilínea
     * @param instrucciones   instrucciones de la ruta vigente (puede ser null)
     * @param tiempoTotalS    tiempo estimado total de la ruta en segundos
     * @param distanciaTotalM distancia total de la ruta en metros
     * @param coordenadasRuta polilínea de la ruta vigente (de RutaDto.coordenadas)
     * @param lat             latitud de la muestra actual
     * @param lng             longitud de la muestra actual
     */
    public Optional<ProgresoDto> calcular(SesionNavegacion sesion,
                                          boolean desvioInstante,
                                          double distanciaARuta,
                                          List<InstruccionDto> instrucciones,
                                          double tiempoTotalS,
                                          double distanciaTotalM,
                                          List<Coordenada> coordenadasRuta,
                                          double lat,
                                          double lng) {

        if (sesion == null || sesion.aristasRuta() == null || sesion.aristasRuta().isEmpty()) {
            return Optional.empty();
        }
        if (coordenadasRuta == null || coordenadasRuta.size() < 2) {
            return Optional.empty();
        }

        // ---- Proyectar sobre la polilínea de la ruta ----
        int n = coordenadasRuta.size();
        double cosLat = Math.cos(Math.toRadians(lat));

        int mejorSeg = 0;
        double mejorDist = Double.MAX_VALUE;

        for (int i = 0; i < n - 1; i++) {
            Coordenada a = coordenadasRuta.get(i);
            Coordenada b = coordenadasRuta.get(i + 1);
            double d = distPuntoSegmento(lat, lng, a.lat(), a.lng(), b.lat(), b.lng(), cosLat);
            if (d < mejorDist) {
                mejorDist = d;
                mejorSeg = i;
            }
        }

        // ---- Distancia restante: desde el punto proyectado hasta el final ----
        // Fracción dentro del segmento mejorSeg
        Coordenada segA = coordenadasRuta.get(mejorSeg);
        Coordenada segB = coordenadasRuta.get(mejorSeg + 1);
        double fraccion = fraccionProyeccion(lat, lng, segA.lat(), segA.lng(),
                segB.lat(), segB.lng(), cosLat);

        // Distancia desde la proyección hasta el extremo del segmento actual
        double distSegActual = haversine(
                lerp(segA.lat(), segB.lat(), fraccion),
                lerp(segA.lng(), segB.lng(), fraccion),
                segB.lat(), segB.lng());

        // Suma del resto de segmentos hasta el final
        double distRestante = distSegActual;
        for (int i = mejorSeg + 1; i < n - 1; i++) {
            Coordenada a = coordenadasRuta.get(i);
            Coordenada b = coordenadasRuta.get(i + 1);
            distRestante += haversine(a.lat(), a.lng(), b.lat(), b.lng());
        }

        // ---- Tiempo restante proporcional ----
        double tiempoRestante = distanciaTotalM > 0
                ? tiempoTotalS * (distRestante / distanciaTotalM)
                : 0.0;

        // ---- Próxima instrucción: primera con indiceCoordenada > mejorSeg ----
        int indiceInstruccion = siguienteInstruccion(instrucciones, mejorSeg);

        return Optional.of(new ProgresoDto(
                desvioInstante,
                Math.round(distanciaARuta * 10.0) / 10.0,
                Math.round(distRestante * 10.0) / 10.0,
                Math.round(tiempoRestante * 10.0) / 10.0,
                indiceInstruccion));
    }

    /**
     * Sobrecarga de compatibilidad sin coordenadas de ruta explícitas.
     * Usa la suma de longitudes de aristas (menos precisa), solo para retrocompatibilidad.
     */
    public Optional<ProgresoDto> calcular(SesionNavegacion sesion,
                                          boolean desvioInstante,
                                          double distanciaARuta,
                                          List<InstruccionDto> instrucciones,
                                          double tiempoTotalS,
                                          double distanciaTotalM) {
        if (sesion == null || sesion.aristasRuta() == null || sesion.aristasRuta().isEmpty()) {
            return Optional.empty();
        }
        int indiceArista = sesion.estadoDesvio().indiceArista();
        double distanciaRestante = GeoRuta.longitudRestante(sesion.aristasRuta(), indiceArista);
        double tiempoRestante = distanciaTotalM > 0
                ? tiempoTotalS * (distanciaRestante / distanciaTotalM)
                : 0.0;
        int indiceInstruccion = siguienteInstruccion(instrucciones,
                sesion.estadoDesvio().indicePunto());
        return Optional.of(new ProgresoDto(
                desvioInstante,
                Math.round(distanciaARuta * 10.0) / 10.0,
                Math.round(distanciaRestante * 10.0) / 10.0,
                Math.round(tiempoRestante * 10.0) / 10.0,
                indiceInstruccion));
    }

    // ---- Helpers geométricos ----

    private static int siguienteInstruccion(List<InstruccionDto> inst, int indiceCoordenada) {
        if (inst == null || inst.isEmpty()) return 0;
        for (int i = 0; i < inst.size(); i++) {
            if (inst.get(i).indiceCoordenada() > indiceCoordenada) return i;
        }
        return inst.size() - 1;
    }

    static double distPuntoSegmento(double latP, double lngP,
                                    double latA, double lngA,
                                    double latB, double lngB,
                                    double cosLat) {
        double ay = (latA - latP) * (Math.PI / 180) * R_METROS;
        double ax = (lngA - lngP) * (Math.PI / 180) * R_METROS * cosLat;
        double by = (latB - latP) * (Math.PI / 180) * R_METROS;
        double bx = (lngB - lngP) * (Math.PI / 180) * R_METROS * cosLat;
        double dx = bx - ax, dy = by - ay;
        double len2 = dx * dx + dy * dy;
        if (len2 == 0.0) return Math.sqrt(ax * ax + ay * ay);
        double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / len2));
        double px = ax + t * dx, py = ay + t * dy;
        return Math.sqrt(px * px + py * py);
    }

    private static double fraccionProyeccion(double latP, double lngP,
                                             double latA, double lngA,
                                             double latB, double lngB,
                                             double cosLat) {
        double ay = (latA - latP) * (Math.PI / 180) * R_METROS;
        double ax = (lngA - lngP) * (Math.PI / 180) * R_METROS * cosLat;
        double by = (latB - latP) * (Math.PI / 180) * R_METROS;
        double bx = (lngB - lngP) * (Math.PI / 180) * R_METROS * cosLat;
        double dx = bx - ax, dy = by - ay;
        double len2 = dx * dx + dy * dy;
        if (len2 == 0.0) return 0.0;
        return Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / len2));
    }

    private static double lerp(double a, double b, double t) {
        return a + t * (b - a);
    }

    static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return R_METROS * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
