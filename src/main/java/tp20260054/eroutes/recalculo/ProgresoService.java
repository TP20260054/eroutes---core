package tp20260054.eroutes.recalculo;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.routing.instrucciones.InstruccionDto;

/**
 * Calcula el progreso de la sesión de navegación para una muestra de posición dada.
 * Usa la proyección sobre la ruta vigente (misma que el {@link DetectorDesvio}).
 */
@Service
@RequiredArgsConstructor
public class ProgresoService {

    /**
     * Calcula el progreso.
     *
     * @param sesion          sesión vigente (con el estado de desvío ya actualizado)
     * @param desvioInstante  true si distanciaARuta supera el umbral en esta muestra
     * @param distanciaARuta  distancia en metros al punto proyectado sobre la ruta
     * @param instrucciones   lista de instrucciones de la RutaDto vigente (puede ser null)
     * @param tiempoTotalS    tiempo estimado total de la ruta en segundos
     * @param distanciaTotalM distancia total de la ruta en metros
     * @return progreso, o {@code Optional.empty()} si no hay sesión/ruta activa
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
        int indicePunto  = sesion.estadoDesvio().indicePunto();

        double distanciaRestante = GeoRuta.longitudRestante(sesion.aristasRuta(), indiceArista);

        double tiempoRestante = distanciaTotalM > 0
                ? tiempoTotalS * (distanciaRestante / distanciaTotalM)
                : 0.0;

        // Próxima instrucción por hacer: primera cuyo indiceCoordenada > indicePunto
        int indiceInstruccion = siguienteInstruccion(instrucciones, indicePunto);

        return Optional.of(new ProgresoDto(
                desvioInstante,
                Math.round(distanciaARuta * 10.0) / 10.0,
                Math.round(distanciaRestante * 10.0) / 10.0,
                Math.round(tiempoRestante * 10.0) / 10.0,
                indiceInstruccion));
    }

    private static int siguienteInstruccion(List<InstruccionDto> instrucciones, int indicePunto) {
        if (instrucciones == null || instrucciones.isEmpty()) return 0;
        for (int i = 0; i < instrucciones.size(); i++) {
            if (instrucciones.get(i).indiceCoordenada() > indicePunto) return i;
        }
        return instrucciones.size() - 1;
    }
}
