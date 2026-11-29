package tp20260054.eroutes.recalculo.dto;

/**
 * Progreso del usuario a lo largo de la ruta vigente.
 *
 * @param fueraDeRuta       true si la distancia a la ruta supera el umbral de desvío en esta muestra
 * @param distanciaARutaM   distancia en metros al punto más cercano de la ruta
 * @param distanciaRestanteM distancia restante en metros a lo largo de la ruta
 * @param tiempoRestanteS   tiempo restante estimado en segundos
 * @param indiceInstruccion índice de la próxima instrucción por ejecutar (en RutaDto.instrucciones)
 */
public record ProgresoDto(
        boolean fueraDeRuta,
        double distanciaARutaM,
        double distanciaRestanteM,
        double tiempoRestanteS,
        int indiceInstruccion) {
}
