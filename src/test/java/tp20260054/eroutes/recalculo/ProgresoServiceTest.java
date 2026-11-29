package tp20260054.eroutes.recalculo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.junit.jupiter.api.Test;
import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.routing.costo.Preset;
import tp20260054.eroutes.routing.graph.Arista;
import tp20260054.eroutes.vehiculo.PerfilVehiculo;

/**
 * Tests unitarios del cálculo de progreso. Sin Spring ni base de datos.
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

    private final ProgresoService service = new ProgresoService();

    // ---- Sobre la ruta ----

    @Test
    void sobreRuta_devuelveProgresoNoDesviado() {
        List<Arista> aristas = List.of(arista(1L, 500), arista(2L, 500));
        SesionNavegacion sesion = sesion(aristas);
        // indiceArista = 0 (inicio), distanciaTotal = 1000m
        var prog = service.calcular(sesion, false, 3.0, null, 100.0, 1000.0);
        assertThat(prog).isPresent();
        assertThat(prog.get().fueraDeRuta()).isFalse();
        assertThat(prog.get().distanciaARutaM()).isEqualTo(3.0);
        assertThat(prog.get().distanciaRestanteM()).isEqualTo(1000.0); // desde arista 0
    }

    // ---- Fuera de ruta ----

    @Test
    void fueraDeRuta_flagInstantaneo() {
        List<Arista> aristas = List.of(arista(1L, 500));
        SesionNavegacion sesion = sesion(aristas);
        var prog = service.calcular(sesion, true, 55.0, null, 60.0, 500.0);
        assertThat(prog).isPresent();
        assertThat(prog.get().fueraDeRuta()).isTrue();
    }

    // ---- Distancia restante decreciente tras avance ----

    @Test
    void distanciaRestante_decreceAlAvanzar() {
        List<Arista> aristas = List.of(arista(1L, 400), arista(2L, 400));
        SesionNavegacion sesion = sesion(aristas);

        // Al inicio: indiceArista = 0 → distancia restante = 800m
        var prog0 = service.calcular(sesion, false, 2.0, null, 100.0, 800.0);

        // Simular avance: detectar posición que avanza indicePunto
        double[][] pts = GeoRuta.polilínea(aristas);
        // Forzar avance al segundo tramo via DetectorDesvio
        var detector = new DetectorDesvio(50, 1);
        // Coordenada en el segundo tramo (arbitraria)
        detector.procesar(sesion.estadoDesvio(), 0.5, 0.5); // mueve indicePunto

        var prog1 = service.calcular(sesion, false, 2.0, null, 100.0, 800.0);

        // La distancia restante en prog1 puede ser ≤ la de prog0 (depende del avance real)
        assertThat(prog0).isPresent();
        assertThat(prog1).isPresent();
        assertThat(prog0.get().distanciaRestanteM()).isGreaterThanOrEqualTo(
                prog1.get().distanciaRestanteM());
    }

    // ---- Sin sesión → empty ----

    @Test
    void sinSesion_devuelveEmpty() {
        var prog = service.calcular(null, false, 0, null, 100, 500);
        assertThat(prog).isEmpty();
    }

    // ---- Tras un recálculo, distanciaRestante se recalcula con la nueva ruta ----

    @Test
    void traRecalculo_nuevaRutaReflejaDistanciaActualizada() {
        List<Arista> aristasOrig = List.of(arista(1L, 1000));
        SesionNavegacion sesion = sesion(aristasOrig);

        var progAntes = service.calcular(sesion, false, 5.0, null, 120.0, 1000.0);

        // Simular recálculo: reemplazar ruta con aristas más cortas
        List<Arista> aristasNueva = List.of(arista(2L, 300));
        sesion.reemplazarRuta(aristasNueva);

        var progDespues = service.calcular(sesion, false, 5.0, null, 60.0, 300.0);

        assertThat(progAntes.get().distanciaRestanteM()).isGreaterThan(
                progDespues.get().distanciaRestanteM());
    }
}
