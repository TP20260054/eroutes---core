package tp20260054.eroutes.routing.instrucciones;

import tp20260054.eroutes.mapeado.dto.Coordenada;

/**
 * Una instrucción de giro en la ruta.
 *
 * @param indice            posición en la lista
 * @param tipo              tipo de maniobra
 * @param calle             nombre de la vía a la que se entra; null si sin nombre
 * @param distanciaM        distancia hasta la siguiente maniobra
 * @param tiempoS           tiempo proporcional hasta la siguiente maniobra
 * @param punto             coordenada donde ocurre la maniobra
 * @param indiceCoordenada  índice en RutaDto.coordenadas donde ocurre
 * @param siguienteTipo     tipo de la siguiente maniobra si está a menos de 30 m; null si no
 */
public record InstruccionDto(
        int indice,
        TipoInstruccion tipo,
        String calle,
        double distanciaM,
        double tiempoS,
        Coordenada punto,
        int indiceCoordenada,
        TipoInstruccion siguienteTipo) {
}
