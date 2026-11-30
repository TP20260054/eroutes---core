package tp20260054.eroutes.recalculo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.routing.costo.Preset;
import tp20260054.eroutes.routing.graph.Arista;
import tp20260054.eroutes.routing.instrucciones.InstruccionDto;
import tp20260054.eroutes.routing.instrucciones.TipoInstruccion;
import tp20260054.eroutes.vehiculo.PerfilVehiculo;

/**
 * Tests unitarios del cálculo de progreso.
 * Usa la nueva firma con polilínea de la ruta.
 */
class ProgresoServiceTest {

    private static final double[][] GEOM = {{0, 0}, {1, 1}};

    private static Arista arista(long id, double longM) {
        return new Arista(1, id, null, "residential", longM, null, false, false, GEOM);
    }

    private static PerfilVehiculo perfil() {
        return new PerfilVehiculo("M", "BICIMOTO", 45, "AUTOMOTOR_MENOR_L", false, List.of());
    }

    private static SesionNavegacion sesion(List<Arista> aristas) {
        return new SesionNavegacion(1L, 1L, perfil(),
                ConfiguracionNavegacion.RULE, Preset.RAPIDA, aristas);
    }

    /** Genera N puntos en línea recta hacia el norte con step metros de separación. */
    private static List<Coordenada> rectaNorte(double lat0, double lng0, int n, double stepM) {
        List<Coordenada> pts = new ArrayList<>();
        double dLat = stepM / 111_320.0;
        for (int i = 0; i < n; i++) pts.add(new Coordenada(lat0 + i * dLat, lng0));
        return pts;
    }

    private final ProgresoService service = new ProgresoService();

    // ---- Sobre la ruta — fueraDeRuta=false ----

    @Test
    void sobreRuta_devuelveProgresoNoDesviado() {
        List<Arista> aristas = List.of(arista(1L, 500), arista(2L, 500));
        SesionNavegacion sesion = sesion(aristas);
        List<Coordenada> coords = rectaNorte(-12.0, -77.0, 100, 10); // 1000 m

        var prog = service.calcular(sesion, false, 3.0, null,
                100.0, 1000.0, coords,
                coords.get(0).lat(), coords.get(0).lng());

        assertThat(prog).isPresent();
        assertThat(prog.get().fueraDeRuta()).isFalse();
        assertThat(prog.get().distanciaARutaM()).isEqualTo(3.0);
        // En el primer punto, restante ≈ longitud total
        assertThat(prog.get().distanciaRestanteM()).isGreaterThan(900);
    }

    // ---- Fuera de ruta — flag instantáneo ----

    @Test
    void fueraDeRuta_flagInstantaneo() {
        List<Arista> aristas = List.of(arista(1L, 500));
        SesionNavegacion sesion = sesion(aristas);
        List<Coordenada> coords = rectaNorte(-12.0, -77.0, 50, 10);

        var prog = service.calcular(sesion, true, 55.0, null,
                60.0, 500.0, coords,
                coords.get(0).lat(), coords.get(0).lng());

        assertThat(prog).isPresent();
        assertThat(prog.get().fueraDeRuta()).isTrue();
    }

    // ---- distanciaRestante decreciente al avanzar ----

    @Test
    void distanciaRestante_decreceAlAvanzar() {
        List<Arista> aristas = List.of(arista(1L, 400), arista(2L, 400));
        SesionNavegacion sesion = sesion(aristas);
        List<Coordenada> coords = rectaNorte(-12.0, -77.0, 80, 10); // 800 m

        // Primera muestra: inicio
        var prog0 = service.calcular(sesion, false, 2.0, null,
                100.0, 800.0, coords,
                coords.get(0).lat(), coords.get(0).lng());

        // Segunda muestra: 400 m más adelante
        var prog1 = service.calcular(sesion, false, 2.0, null,
                100.0, 800.0, coords,
                coords.get(39).lat(), coords.get(39).lng()); // índice ~40 = ~400m

        assertThat(prog0).isPresent();
        assertThat(prog1).isPresent();
        assertThat(prog1.get().distanciaRestanteM())
                .isLessThan(prog0.get().distanciaRestanteM());
    }

    // ---- distanciaRestante ≈ 0 en el último punto ----

    @Test
    void distanciaRestante_ceroCercaDelFinal() {
        List<Arista> aristas = List.of(arista(1L, 500));
        SesionNavegacion sesion = sesion(aristas);
        List<Coordenada> coords = rectaNorte(-12.0, -77.0, 50, 10); // 500 m

        // Muestra en el penúltimo punto
        int ultimo = coords.size() - 1;
        var prog = service.calcular(sesion, false, 0.0, null,
                60.0, 500.0, coords,
                coords.get(ultimo).lat(), coords.get(ultimo).lng());

        assertThat(prog).isPresent();
        assertThat(prog.get().distanciaRestanteM()).isLessThan(5.0); // ≈ 0
    }

    // ---- indiceInstruccion avanza al progresar ----

    @Test
    void indiceInstruccion_avanzaConElProgreso() {
        List<Arista> aristas = List.of(arista(1L, 1000));
        SesionNavegacion sesion = sesion(aristas);
        List<Coordenada> coords = rectaNorte(-12.0, -77.0, 100, 10); // 1000 m

        // Instrucciones en los índices 0, 30 y 70
        List<InstruccionDto> inst = List.of(
                new InstruccionDto(0, TipoInstruccion.SALIDA,  null, 300, 30, coords.get(0),  0,  null),
                new InstruccionDto(1, TipoInstruccion.GIRO_DERECHA, null, 400, 40, coords.get(30), 30, null),
                new InstruccionDto(2, TipoInstruccion.LLEGADA, null, 0,   0,  coords.get(70), 70, null));

        // Al inicio: próxima instrucción = 0 (SALIDA todavía no pasada → próxima = índice 1?)
        // La lógica: "primera cuyo indiceCoordenada > indicePunto"
        // Con indicePunto=0 → la primera con indiceCoordenada > 0 es la [1] (índice 30)
        var p0 = service.calcular(sesion, false, 0.5, inst,
                120.0, 1000.0, coords, coords.get(0).lat(), coords.get(0).lng());

        // A mitad de camino (coord 50): próxima = instrucción con indiceCoordenada > 50 → la [2] (índice 70)
        var p50 = service.calcular(sesion, false, 0.5, inst,
                120.0, 1000.0, coords, coords.get(50).lat(), coords.get(50).lng());

        assertThat(p0).isPresent();
        assertThat(p50).isPresent();
        assertThat(p50.get().indiceInstruccion())
                .isGreaterThanOrEqualTo(p0.get().indiceInstruccion());
    }

    // ---- indiceInstruccion llega al último en la última coordenada ----

    @Test
    void indiceInstruccion_lleganAlUltimoAlFinal() {
        List<Arista> aristas = List.of(arista(1L, 500));
        SesionNavegacion sesion = sesion(aristas);
        List<Coordenada> coords = rectaNorte(-12.0, -77.0, 50, 10);
        int lastIdx = coords.size() - 1;

        List<InstruccionDto> inst = List.of(
                new InstruccionDto(0, TipoInstruccion.SALIDA,  null, 490, 59, coords.get(0),    0,       null),
                new InstruccionDto(1, TipoInstruccion.LLEGADA, null, 0,   0,  coords.get(lastIdx), lastIdx, null));

        var prog = service.calcular(sesion, false, 0.0, inst,
                60.0, 500.0, coords,
                coords.get(lastIdx).lat(), coords.get(lastIdx).lng());

        assertThat(prog).isPresent();
        // En la última coordenada, la próxima instrucción por hacer es la LLEGADA (índice 1)
        assertThat(prog.get().indiceInstruccion()).isEqualTo(inst.size() - 1);
    }

    // ---- Tras un recálculo, se calcula sobre la ruta nueva ----

    @Test
    void traRecalculo_nuevaRutaReflejaDistanciaActualizada() {
        List<Arista> aristasOrig = List.of(arista(1L, 1000));
        SesionNavegacion sesion = sesion(aristasOrig);
        List<Coordenada> coordsOrig = rectaNorte(-12.0, -77.0, 100, 10);

        var progAntes = service.calcular(sesion, false, 5.0, null,
                120.0, 1000.0, coordsOrig,
                coordsOrig.get(0).lat(), coordsOrig.get(0).lng());

        // Simular recálculo: ruta más corta
        List<Arista> aristasNueva = List.of(arista(2L, 300));
        List<Coordenada> coordsNueva = rectaNorte(-12.0, -77.0, 30, 10); // 300 m
        sesion.reemplazarRuta(aristasNueva);

        var progDespues = service.calcular(sesion, false, 5.0, null,
                36.0, 300.0, coordsNueva,
                coordsNueva.get(0).lat(), coordsNueva.get(0).lng());

        assertThat(progAntes.get().distanciaRestanteM()).isGreaterThan(
                progDespues.get().distanciaRestanteM());
    }

    // ---- Sin sesión ----

    @Test
    void sinSesion_devuelveEmpty() {
        var prog = service.calcular(null, false, 0, null, 100, 500,
                rectaNorte(-12.0, -77.0, 10, 10), -12.0, -77.0);
        assertThat(prog).isEmpty();
    }
}
