package tp20260054.eroutes.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.routing.dto.TramoRutaDto;
import tp20260054.eroutes.routing.instrucciones.CalculadorInstrucciones;
import tp20260054.eroutes.routing.instrucciones.InstruccionDto;
import tp20260054.eroutes.routing.instrucciones.TipoInstruccion;

/**
 * Tests unitarios del calculador de instrucciones de giro. Sin Spring.
 */
class InstruccionesTest {

    // ---- Helpers para construir tramos ----

    /** Tramo que va en línea recta hacia el norte a lo largo de las coordenadas dadas. */
    private static TramoRutaDto tramoRecto(String nombre, double longM, Coordenada... pts) {
        return new TramoRutaDto(1L, nombre, "residential", longM, List.of(pts));
    }

    // ---- Prueba: recta larga → SALIDA + LLEGADA solamente ----

    @Test
    void recta_soloSalidaYLlegada() {
        Coordenada a = new Coordenada(-12.000, -77.000);
        Coordenada b = new Coordenada(-12.001, -77.000);
        Coordenada c = new Coordenada(-12.002, -77.000);
        Coordenada d = new Coordenada(-12.003, -77.000);

        List<TramoRutaDto> tramos = List.of(
                tramoRecto("Calle A", 400, a, b, c, d));
        List<Coordenada> coords = List.of(a, b, c, d);

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 60, 400);

        // Con un único tramo: SALIDA + LLEGADA
        assertThat(inst).hasSize(2);
        assertThat(inst.get(0).tipo()).isEqualTo(TipoInstruccion.SALIDA);
        assertThat(inst.get(1).tipo()).isEqualTo(TipoInstruccion.LLEGADA);
    }

    // ---- Giro a la derecha ----

    @Test
    void giro_derecha_detectadoCorrectamente() {
        // Tramo 1: va hacia el norte.  Tramo 2: gira 90° a la derecha (este).
        List<TramoRutaDto> tramos = List.of(
                tramoRecto("Norte", 200,
                        new Coordenada(-12.004, -77.000),
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.000, -77.000)),
                tramoRecto("Este", 200,
                        new Coordenada(-12.000, -77.000),
                        new Coordenada(-12.000, -76.998),
                        new Coordenada(-12.000, -76.996)));

        List<Coordenada> coords = List.of(
                new Coordenada(-12.004, -77.000),
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.000, -77.000),
                new Coordenada(-12.000, -76.998),
                new Coordenada(-12.000, -76.996));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 60, 400);

        // Debe haber una instrucción de giro a la derecha entre SALIDA y LLEGADA
        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.GIRO_DERECHA);
    }

    // ---- Giro a la izquierda ----

    @Test
    void giro_izquierda_detectadoCorrectamente() {
        // Tramo 1: norte.  Tramo 2: gira 90° a la izquierda (oeste).
        List<TramoRutaDto> tramos = List.of(
                tramoRecto("Norte", 200,
                        new Coordenada(-12.004, -77.000),
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.000, -77.000)),
                tramoRecto("Oeste", 200,
                        new Coordenada(-12.000, -77.000),
                        new Coordenada(-12.000, -77.002),
                        new Coordenada(-12.000, -77.004)));

        List<Coordenada> coords = List.of(
                new Coordenada(-12.004, -77.000),
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.000, -77.000),
                new Coordenada(-12.000, -77.002),
                new Coordenada(-12.000, -77.004));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 60, 400);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.GIRO_IZQUIERDA);
    }

    // ---- Giro ligero ----

    @Test
    void giro_ligero_detectado() {
        // Desviación de ~30° a la derecha
        double delta = 30.0;
        double rad = Math.toRadians(delta);
        // Punto de unión: (-12.000, -77.000)
        // Tramo 1 llega desde el sur (rumbo norte = 0°)
        // Tramo 2 sale con rumbo 30° (ligero derecha)
        double dLat = Math.cos(rad) * 0.001;
        double dLng = Math.sin(rad) * 0.001;

        List<TramoRutaDto> tramos = List.of(
                tramoRecto("A", 200,
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.000, -77.000)),
                tramoRecto("B", 200,
                        new Coordenada(-12.000, -77.000),
                        new Coordenada(-12.000 + dLat, -77.000 + dLng)));

        List<Coordenada> coords = List.of(
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.000, -77.000),
                new Coordenada(-12.000 + dLat, -77.000 + dLng));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 60, 400);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.GIRO_LIGERO_DERECHA);
    }

    // ---- Retorno ----

    @Test
    void retorno_detectado() {
        // Tramo 1 va al norte, tramo 2 regresa al sur (180° giro)
        List<TramoRutaDto> tramos = List.of(
                tramoRecto("A", 200,
                        new Coordenada(-12.004, -77.000),
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.000, -77.000)),
                tramoRecto("A", 200,
                        new Coordenada(-12.000, -77.000),
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.004, -77.000)));

        List<Coordenada> coords = List.of(
                new Coordenada(-12.004, -77.000),
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.000, -77.000),
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.004, -77.000));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 60, 400);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.RETORNO);
    }

    // ---- LLEGADA es el último punto ----

    @Test
    void llegada_esUltimoElemento() {
        List<TramoRutaDto> tramos = List.of(
                tramoRecto("A", 200,
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.001, -77.000),
                        new Coordenada(-12.000, -77.000)));

        List<Coordenada> coords = List.of(
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.001, -77.000),
                new Coordenada(-12.000, -77.000));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 30, 200);

        assertThat(inst.get(inst.size() - 1).tipo()).isEqualTo(TipoInstruccion.LLEGADA);
        // La llegada ocurre en el último punto de coordenadas
        assertThat(inst.get(inst.size() - 1).indiceCoordenada()).isEqualTo(coords.size() - 1);
    }

    // ---- Fusión de continuaciones: mismo nombre, tramo largo → conserva ----

    @Test
    void continuar_calleDistintaYTramoLargo_conservado() {
        // Tramo A (norte) seguido de tramo B con misma dirección pero distinto nombre
        // y longitud > 300m → debe conservar el CONTINUAR
        List<TramoRutaDto> tramos = List.of(
                tramoRecto("Calle A", 400,
                        new Coordenada(-12.004, -77.000),
                        new Coordenada(-12.002, -77.000),
                        new Coordenada(-12.000, -77.000)),
                tramoRecto("Calle B", 400,  // mismo rumbo → CONTINUAR; nombre distinto; >300m
                        new Coordenada(-12.000, -77.000),
                        new Coordenada(-11.998, -77.000),
                        new Coordenada(-11.996, -77.000)));

        List<Coordenada> coords = List.of(
                new Coordenada(-12.004, -77.000),
                new Coordenada(-12.002, -77.000),
                new Coordenada(-12.000, -77.000),
                new Coordenada(-11.998, -77.000),
                new Coordenada(-11.996, -77.000));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, coords, 120, 800);

        // Debe contener un CONTINUAR con la calle B
        boolean tieneContinuarCalleB = inst.stream()
                .anyMatch(i -> i.tipo() == TipoInstruccion.CONTINUAR
                        && "Calle B".equals(i.calle()));
        assertThat(tieneContinuarCalleB).isTrue();
    }

    // ---- Clasificación de ángulos ----

    @Test
    void clasificacion_angulos_correcta() {
        assertThat(CalculadorInstrucciones.clasificarAngulo(10))
                .isEqualTo(TipoInstruccion.CONTINUAR);
        assertThat(CalculadorInstrucciones.clasificarAngulo(40))
                .isEqualTo(TipoInstruccion.GIRO_LIGERO_DERECHA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(-40))
                .isEqualTo(TipoInstruccion.GIRO_LIGERO_IZQUIERDA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(90))
                .isEqualTo(TipoInstruccion.GIRO_DERECHA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(-90))
                .isEqualTo(TipoInstruccion.GIRO_IZQUIERDA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(170))
                .isEqualTo(TipoInstruccion.RETORNO);
    }
}
