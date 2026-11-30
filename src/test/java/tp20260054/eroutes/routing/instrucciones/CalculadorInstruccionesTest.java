package tp20260054.eroutes.routing.instrucciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.CONTINUAR;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.GIRO_DERECHA;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.GIRO_IZQUIERDA;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.GIRO_LIGERO_DERECHA;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.GIRO_LIGERO_IZQUIERDA;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.LLEGADA;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.RETORNO;
import static tp20260054.eroutes.routing.instrucciones.TipoInstruccion.SALIDA;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.routing.dto.TramoRutaDto;

/**
 * Pruebas de {@link CalculadorInstrucciones} con geometrías sintéticas en San Isidro.
 * Cada ruta se construye como en {@code RutaBuilder}: polilínea global que comparte el punto
 * de unión entre tramos, y distancia de la ruta = suma de longitudes de tramo (redondeada a 0,1).
 */
class CalculadorInstruccionesTest {

    private static final double LAT0 = -12.0950;
    private static final double LNG0 = -77.0300;

    // =========================================================================
    // Constructor de rutas sintéticas
    // =========================================================================

    /** Segmento recto con rumbo (0 = norte, 90 = este), largo y separación de vértices. */
    private record Seg(double rumbo, double largoM, double pasoM) {}

    private static Seg seg(double rumbo, double largoM) { return new Seg(rumbo, largoM, 10.0); }
    private static Seg seg(double rumbo, double largoM, double pasoM) { return new Seg(rumbo, largoM, pasoM); }

    private static final class Ruta {
        final List<Coordenada> coords = new ArrayList<>();
        final List<TramoRutaDto> tramos = new ArrayList<>();
        long siguienteId = 1;

        Ruta() { coords.add(new Coordenada(LAT0, LNG0)); }

        Ruta tramo(String nombre, Seg... segs) {
            List<Coordenada> pts = new ArrayList<>();
            Coordenada actual = coords.get(coords.size() - 1);
            pts.add(actual);
            for (Seg s : segs) {
                int pasos = Math.max(1, (int) Math.round(s.largoM() / s.pasoM()));
                double d = s.largoM() / pasos;
                for (int i = 0; i < pasos; i++) {
                    actual = mover(actual, s.rumbo(), d);
                    pts.add(actual);
                }
            }
            double largo = 0;
            for (int i = 1; i < pts.size(); i++) {
                largo += CalculadorInstrucciones.haversine(pts.get(i - 1).lat(), pts.get(i - 1).lng(),
                        pts.get(i).lat(), pts.get(i).lng());
            }
            tramos.add(new TramoRutaDto(siguienteId++, nombre, "residential", largo, pts));
            coords.addAll(pts.subList(1, pts.size()));
            return this;
        }

        double distanciaM() {
            return Math.round(tramos.stream().mapToDouble(TramoRutaDto::longitudM).sum() * 10.0) / 10.0;
        }

        double tiempoS() { return Math.round(distanciaM() / 5.0 * 10.0) / 10.0; } // ~18 km/h

        List<InstruccionDto> calcular() {
            List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                    tramos, coords, tiempoS(), distanciaM());
            verificarInvariantes(this, inst);
            return inst;
        }
    }

    private static Coordenada mover(Coordenada c, double rumboDeg, double metros) {
        double rad = Math.toRadians(rumboDeg);
        double dLat = Math.cos(rad) * metros / 111_320.0;
        double dLng = Math.sin(rad) * metros / (111_320.0 * Math.cos(Math.toRadians(c.lat())));
        return new Coordenada(c.lat() + dLat, c.lng() + dLng);
    }

    private static List<TipoInstruccion> tipos(List<InstruccionDto> inst) {
        return inst.stream().map(InstruccionDto::tipo).toList();
    }

    /** Invariantes del requisito 5 y 6, comprobadas en todas las pruebas. */
    private static void verificarInvariantes(Ruta r, List<InstruccionDto> inst) {
        assertThat(inst).hasSizeGreaterThanOrEqualTo(2);
        assertThat(inst.get(0).tipo()).isEqualTo(SALIDA);
        assertThat(inst.get(0).indiceCoordenada()).isZero();
        assertThat(inst.get(0).calle()).isEqualTo(r.tramos.get(0).nombre());
        InstruccionDto ultima = inst.get(inst.size() - 1);
        assertThat(ultima.tipo()).isEqualTo(LLEGADA);
        assertThat(ultima.indiceCoordenada()).isEqualTo(r.coords.size() - 1);
        assertThat(ultima.distanciaM()).isZero();
        assertThat(ultima.siguienteTipo()).isNull();

        double sumaDist = inst.stream().mapToDouble(InstruccionDto::distanciaM).sum();
        double sumaTiempo = inst.stream().mapToDouble(InstruccionDto::tiempoS).sum();
        assertThat(sumaDist).as("suma de distanciaM = distancia de la ruta").isCloseTo(r.distanciaM(), within(1.0));
        assertThat(sumaTiempo).as("suma de tiempoS = tiempo de la ruta").isCloseTo(r.tiempoS(), within(1.0));

        for (int i = 0; i < inst.size(); i++) {
            InstruccionDto x = inst.get(i);
            assertThat(x.indice()).isEqualTo(i);
            assertThat(x.punto()).isEqualTo(r.coords.get(x.indiceCoordenada()));
            assertThat(x.distanciaM()).isGreaterThanOrEqualTo(0.0);
            assertThat(x.tiempoS()).isGreaterThanOrEqualTo(0.0);
            if (i < inst.size() - 1) {
                InstruccionDto y = inst.get(i + 1);
                assertThat(y.indiceCoordenada()).isGreaterThan(x.indiceCoordenada());
                boolean extremos = x.tipo() == SALIDA && y.tipo() == LLEGADA;
                if (!extremos) {
                    assertThat(x.distanciaM()).as("maniobras %d y %d a menos de 15 m", i, i + 1)
                            .isGreaterThanOrEqualTo(15.0);
                }
                if (x.distanciaM() < 30.0) assertThat(x.siguienteTipo()).isEqualTo(y.tipo());
                else assertThat(x.siguienteTipo()).isNull();
                if (x.tipo() == CONTINUAR) {
                    assertThat(x.distanciaM()).as("CONTINUAR solo con más de 300 m").isGreaterThan(300.0);
                }
            }
        }
    }

    // =========================================================================
    // Casos básicos
    // =========================================================================

    @Test
    void recta_soloSalidaYLlegada() {
        Ruta r = new Ruta().tramo("Av. Arequipa", seg(0, 500));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, LLEGADA);
        assertThat(inst.get(0).distanciaM()).isCloseTo(r.distanciaM(), within(0.05));
    }

    @Test
    void recta_partidaEnVariosTramosDelMismoNombre_sinRelleno() {
        Ruta r = new Ruta()
                .tramo("Av. Arequipa", seg(0, 120))
                .tramo("Av. Arequipa", seg(0, 90))
                .tramo("AV. AREQUIPA ", seg(0, 150))
                .tramo("Av. Arequipa", seg(0, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    @Test
    void giroDerecha() {
        Ruta r = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Calle B", seg(90, 200));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_DERECHA, LLEGADA);
        assertThat(inst.get(1).calle()).isEqualTo("Calle B");
        assertThat(inst.get(1).indiceCoordenada()).isEqualTo(r.tramos.get(0).coordenadas().size() - 1);
        assertThat(inst.get(0).distanciaM()).isCloseTo(200.0, within(0.5));
    }

    @Test
    void giroIzquierda() {
        Ruta r = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Calle B", seg(270, 200));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_IZQUIERDA, LLEGADA);
        assertThat(inst.get(1).calle()).isEqualTo("Calle B");
    }

    @Test
    void giroLigero_derechaEIzquierda_conCambioDeCalle() {
        Ruta der = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Av. B", seg(40, 200));
        assertThat(tipos(der.calcular())).containsExactly(SALIDA, GIRO_LIGERO_DERECHA, LLEGADA);

        Ruta izq = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Av. B", seg(-30, 200));
        assertThat(tipos(izq.calcular())).containsExactly(SALIDA, GIRO_LIGERO_IZQUIERDA, LLEGADA);
    }

    @Test
    void giroLigero_menorA35_mismaCalle_seOmite() {
        Ruta r = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Av. A", seg(30, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    @Test
    void giroLigero_menorA35_tramosSinNombre_cuentaComoMismaCalle() {
        Ruta r = new Ruta().tramo(null, seg(0, 200)).tramo(null, seg(-30, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    @Test
    void giroLigero_de45_mismaCalle_seConserva() {
        Ruta r = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Av. A", seg(45, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, GIRO_LIGERO_DERECHA, LLEGADA);
    }

    @Test
    void retorno_enUnVertice() {
        Ruta r = new Ruta().tramo("Av. A", seg(0, 200)).tramo("Av. A", seg(180, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, RETORNO, LLEGADA);
    }

    @Test
    void retorno_alrededorDeBerma_dosGirosDe90a8m() {
        Ruta r = new Ruta()
                .tramo("Av. A", seg(0, 200))
                .tramo(null, seg(90, 8, 8))
                .tramo("Av. A", seg(180, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, RETORNO, LLEGADA);
    }

    // =========================================================================
    // Agrupación y fusión
    // =========================================================================

    @Test
    void curvaSuave_conVariosVertices_noGeneraManiobras() {
        // 30 vértices de 3° cada 10 m: 90° en 300 m. En 30 m solo se acumulan 12°.
        Seg[] curva = new Seg[30];
        for (int i = 0; i < curva.length; i++) curva[i] = seg(3.0 * (i + 1), 10);
        Ruta r = new Ruta().tramo("Av. Del Ejército", seg(0, 100)).tramo("Av. Del Ejército", curva);
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    @Test
    void ruidoDeDigitalizacion_zigzag_seAnula() {
        // +30° y −30° a 4 m: la suma con signo es 0
        Ruta r = new Ruta()
                .tramo("Av. A", seg(0, 200))
                .tramo("Av. A", seg(30, 4, 4), seg(0, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    @Test
    void dosCurvasDe45Seguidas_sonUnGiroDe90() {
        // Si se tomara el máximo saldría GIRO_LIGERO; sumando sale GIRO
        Ruta r = new Ruta()
                .tramo("Av. A", seg(0, 200))
                .tramo("Calle B", seg(45, 12, 12), seg(90, 200));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_DERECHA, LLEGADA);
        assertThat(inst.get(1).calle()).isEqualTo("Calle B");
    }

    @Test
    void dosGiros_a6m_seFusionanConElAnguloTotal() {
        // 60° + 60° a 6 m → un único giro de 120° (GIRO_DERECHA, no dos)
        Ruta r = new Ruta()
                .tramo("A", seg(0, 200))
                .tramo("B", seg(60, 6, 1))
                .tramo("C", seg(120, 200));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_DERECHA, LLEGADA);
        assertThat(inst.get(1).calle()).isEqualTo("C");
    }

    @Test
    void dosGiros_a6m_queSumanMasDe135_sonRetorno() {
        Ruta r = new Ruta()
                .tramo("A", seg(0, 200))
                .tramo("B", seg(80, 6, 1))
                .tramo("C", seg(160, 200));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, RETORNO, LLEGADA);
    }

    @Test
    void esquinaConDosVertices_ochava_unSoloGiro() {
        // Esquina achaflanada: dos vértices de 45° separados 4 m dentro del tramo de llegada
        Ruta r = new Ruta()
                .tramo("Calle Los Laureles", seg(0, 150))
                .tramo("Calle Las Palmeras", seg(315, 4, 4), seg(270, 150));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_IZQUIERDA, LLEGADA);
        assertThat(inst.get(1).calle()).isEqualTo("Calle Las Palmeras");
    }

    @Test
    void giroCercaDeLaLlegada_llevaSiguienteTipo() {
        Ruta r = new Ruta().tramo("A", seg(0, 200)).tramo("B", seg(90, 20, 5));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_DERECHA, LLEGADA);
        assertThat(inst.get(1).siguienteTipo()).isEqualTo(LLEGADA);
        assertThat(inst.get(0).siguienteTipo()).isNull();
    }

    @Test
    void salidaSeguidaDeGiro_a20m_llevaSiguienteTipo() {
        Ruta r = new Ruta().tramo("A", seg(0, 20, 5)).tramo("B", seg(90, 200));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_DERECHA, LLEGADA);
        assertThat(inst.get(0).siguienteTipo()).isEqualTo(GIRO_DERECHA);
    }

    @Test
    void giroAMenosDe15mDeLaLlegada_seFundeConLaLlegada() {
        Ruta r = new Ruta().tramo("A", seg(0, 200)).tramo("B", seg(90, 10, 5));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    // =========================================================================
    // CONTINUAR
    // =========================================================================

    @Test
    void cambioDeNombre_enTramoLargo_emiteContinuar() {
        Ruta r = new Ruta().tramo("Calle A", seg(0, 400)).tramo("Calle B", seg(0, 400));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, CONTINUAR, LLEGADA);
        assertThat(inst.get(1).calle()).isEqualTo("Calle B");
        assertThat(inst.get(1).indiceCoordenada()).isEqualTo(r.tramos.get(0).coordenadas().size() - 1);
    }

    @Test
    void cambioDeNombre_enTramoCorto_noEmiteContinuar() {
        Ruta r = new Ruta().tramo("Calle A", seg(0, 400)).tramo("Calle B", seg(0, 250));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    @Test
    void cambioDeNombre_conGiroDespuesAMenosDe300m_noEmiteContinuar() {
        Ruta r = new Ruta()
                .tramo("Calle A", seg(0, 400))
                .tramo("Calle B", seg(0, 200))
                .tramo("Calle C", seg(90, 400));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, GIRO_DERECHA, LLEGADA);
    }

    @Test
    void cambioDeNombre_queVuelveAlNombreAnterior_noEmiteContinuar() {
        Ruta r = new Ruta()
                .tramo("Calle A", seg(0, 400))
                .tramo("Puente X", seg(0, 10, 5))
                .tramo("Calle A", seg(0, 400));
        assertThat(tipos(r.calcular())).containsExactly(SALIDA, LLEGADA);
    }

    // =========================================================================
    // Rutas mínimas
    // =========================================================================

    @Test
    void rutaDeUnSoloTramo_conVariosPuntos() {
        Ruta r = new Ruta().tramo("Av. Camino Real", seg(0, 80, 20), seg(10, 60, 20));
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, LLEGADA);
        assertThat(inst.get(0).calle()).isEqualTo("Av. Camino Real");
    }

    @Test
    void rutaDeDosPuntos() {
        Ruta r = new Ruta().tramo("Calle Corta", seg(90, 50, 50));
        assertThat(r.coords).hasSize(2);
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, LLEGADA);
        assertThat(inst.get(0).indiceCoordenada()).isZero();
        assertThat(inst.get(1).indiceCoordenada()).isEqualTo(1);
        assertThat(inst.get(0).distanciaM()).isEqualTo(r.distanciaM());
        assertThat(inst.get(0).tiempoS()).isEqualTo(r.tiempoS());
    }

    @Test
    void entradaVacia_listaVacia() {
        assertThat(CalculadorInstrucciones.calcular(List.of(), List.of(), 0, 0)).isEmpty();
    }

    // =========================================================================
    // Ruta realista con ruido (equivalente a la que producía CONTINUAR de relleno)
    // =========================================================================

    @Test
    void rutaUrbanaRealista_soloManiobrasReales() {
        Ruta r = new Ruta()
                // Avenida partida en tramos por cada cruce, con micro-desvíos de digitalización
                .tramo("Av. Arequipa", seg(0, 110), seg(1.5, 40))
                .tramo("Av. Arequipa", seg(-1.0, 90))
                .tramo("Av. Arequipa", seg(0.5, 120))
                // Esquina con ochava (dos vértices) → giro a la derecha
                .tramo("Calle Los Laureles", seg(45, 5, 5), seg(90, 140))
                .tramo("Calle Los Laureles", seg(102, 110))          // curva de 12°: nada
                // Cambio de nombre seguido de 420 m sin maniobras → CONTINUAR
                .tramo("Calle Las Palmeras", seg(100, 200))
                .tramo("Calle Las Palmeras", seg(95, 220))
                // Giro a la izquierda y llegada
                .tramo("Av. Los Libertadores", seg(10, 160))
                .tramo(null, seg(10, 40));                           // tramo final sin nombre
        List<InstruccionDto> inst = r.calcular();
        assertThat(tipos(inst)).containsExactly(SALIDA, GIRO_DERECHA, CONTINUAR, GIRO_IZQUIERDA, LLEGADA);
        assertThat(inst.get(0).calle()).isEqualTo("Av. Arequipa");
        assertThat(inst.get(1).calle()).isEqualTo("Calle Los Laureles");
        assertThat(inst.get(2).calle()).isEqualTo("Calle Las Palmeras");
        assertThat(inst.get(3).calle()).isEqualTo("Av. Los Libertadores");
    }

    // =========================================================================
    // Clasificación
    // =========================================================================

    @Test
    void clasificacion_limites() {
        assertThat(CalculadorInstrucciones.clasificarAngulo(19.9)).isEqualTo(CONTINUAR);
        assertThat(CalculadorInstrucciones.clasificarAngulo(20)).isEqualTo(GIRO_LIGERO_DERECHA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(-59.9)).isEqualTo(GIRO_LIGERO_IZQUIERDA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(60)).isEqualTo(GIRO_DERECHA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(-135)).isEqualTo(GIRO_IZQUIERDA);
        assertThat(CalculadorInstrucciones.clasificarAngulo(135.1)).isEqualTo(RETORNO);
        assertThat(CalculadorInstrucciones.clasificarAngulo(-180)).isEqualTo(RETORNO);
    }
}
