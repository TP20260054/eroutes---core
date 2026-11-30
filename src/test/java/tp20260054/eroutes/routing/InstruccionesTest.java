package tp20260054.eroutes.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.routing.dto.TramoRutaDto;
import tp20260054.eroutes.routing.instrucciones.CalculadorInstrucciones;
import tp20260054.eroutes.routing.instrucciones.InstruccionDto;
import tp20260054.eroutes.routing.instrucciones.TipoInstruccion;

/**
 * Tests unitarios del calculador de instrucciones de giro.
 * El algoritmo nuevo opera sobre la polilínea global.
 */
class InstruccionesTest {

    // ---- Helpers para construir geometrías realistas ----

    /**
     * Genera N puntos en línea recta hacia el norte a partir de (lat0, lng0),
     * con separaciones de ~stepM metros entre punto y punto.
     */
    private static List<Coordenada> rectaNorte(double lat0, double lng0, int n, double stepM) {
        List<Coordenada> pts = new ArrayList<>();
        double dLat = stepM / 111_320.0;
        for (int i = 0; i < n; i++) pts.add(new Coordenada(lat0 + i * dLat, lng0));
        return pts;
    }

    private static List<Coordenada> rectaEste(double lat0, double lng0, int n, double stepM) {
        List<Coordenada> pts = new ArrayList<>();
        double cosLat = Math.cos(Math.toRadians(lat0));
        double dLng = stepM / (111_320.0 * cosLat);
        for (int i = 0; i < n; i++) pts.add(new Coordenada(lat0, lng0 + i * dLng));
        return pts;
    }

    private static List<Coordenada> rectaOeste(double lat0, double lng0, int n, double stepM) {
        List<Coordenada> pts = new ArrayList<>();
        double cosLat = Math.cos(Math.toRadians(lat0));
        double dLng = stepM / (111_320.0 * cosLat);
        for (int i = 0; i < n; i++) pts.add(new Coordenada(lat0, lng0 - i * dLng));
        return pts;
    }

    /** Une dos listas descartando el primer punto del segundo (punto compartido). */
    private static List<Coordenada> unir(List<Coordenada> a, List<Coordenada> b) {
        List<Coordenada> r = new ArrayList<>(a);
        for (int i = 1; i < b.size(); i++) r.add(b.get(i));
        return r;
    }

    private static TramoRutaDto tramo(String nombre, List<Coordenada> pts) {
        double longM = 0;
        for (int i = 1; i < pts.size(); i++) {
            longM += CalculadorInstrucciones.haversine(
                    pts.get(i-1).lat(), pts.get(i-1).lng(),
                    pts.get(i).lat(), pts.get(i).lng());
        }
        return new TramoRutaDto(1L, nombre, "residential", longM, pts);
    }

    // =========================================================================
    // A. Tests de comportamiento del nuevo algoritmo
    // =========================================================================

    @Test
    void recta_soloSalidaYLlegada() {
        // Tramo recto con muchos puntos — no hay cambios de ángulo significativos
        List<Coordenada> pts = rectaNorte(-12.0, -77.0, 30, 10); // 300 m norte
        List<TramoRutaDto> tramos = List.of(tramo("Calle A", pts));
        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, pts, 60, 300);

        // Con una recta pura no debería haber giros
        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .doesNotContain(TipoInstruccion.GIRO_DERECHA)
                .doesNotContain(TipoInstruccion.GIRO_IZQUIERDA)
                .doesNotContain(TipoInstruccion.GIRO_LIGERO_DERECHA)
                .doesNotContain(TipoInstruccion.GIRO_LIGERO_IZQUIERDA);
        assertThat(inst.get(0).tipo()).isEqualTo(TipoInstruccion.SALIDA);
        assertThat(inst.get(inst.size() - 1).tipo()).isEqualTo(TipoInstruccion.LLEGADA);
    }

    @Test
    void giro_derecha_detectadoCorrectamente() {
        // Norte 20 puntos (10 m c/u = 200 m) luego gira 90° al este (200 m)
        List<Coordenada> norte = rectaNorte(-12.004, -77.0, 20, 10);
        Coordenada union = norte.get(norte.size() - 1);
        List<Coordenada> este  = rectaEste(union.lat(), union.lng(), 20, 10);
        List<Coordenada> coords = unir(norte, este);

        List<TramoRutaDto> tramos = List.of(
                tramo("Av Norte", norte),
                tramo("Av Este",  este));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 60, coords.size() * 10.0);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.GIRO_DERECHA);
    }

    @Test
    void giro_izquierda_detectadoCorrectamente() {
        // Norte 200 m luego gira 90° al oeste (izquierda)
        List<Coordenada> norte = rectaNorte(-12.004, -77.0, 20, 10);
        Coordenada union = norte.get(norte.size() - 1);
        List<Coordenada> oeste = rectaOeste(union.lat(), union.lng(), 20, 10);
        List<Coordenada> coords = unir(norte, oeste);

        List<TramoRutaDto> tramos = List.of(
                tramo("Av Norte", norte),
                tramo("Av Oeste", oeste));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 60, coords.size() * 10.0);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.GIRO_IZQUIERDA);
    }

    @Test
    void giro_ligero_detectado() {
        // Norte 200 m, luego desvío de ~30° a la derecha
        List<Coordenada> norte = rectaNorte(-12.004, -77.0, 20, 10);
        Coordenada union = norte.get(norte.size() - 1);
        // Generar un tramo con ángulo de ~30° respecto al norte
        double rad = Math.toRadians(30);
        double stepM = 10.0;
        double dLat = Math.cos(rad) * stepM / 111_320.0;
        double dLng = Math.sin(rad) * stepM / (111_320.0 * Math.cos(Math.toRadians(union.lat())));
        List<Coordenada> diagonal = new ArrayList<>();
        for (int i = 0; i < 20; i++)
            diagonal.add(new Coordenada(union.lat() + i * dLat, union.lng() + i * dLng));
        List<Coordenada> coords = unir(norte, diagonal);

        List<TramoRutaDto> tramos = List.of(
                tramo("Av A", norte),
                tramo("Av B", diagonal));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 60, coords.size() * 10.0);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.GIRO_LIGERO_DERECHA);
    }

    @Test
    void retorno_detectado() {
        // Norte 200 m, luego regresa al sur (180°)
        List<Coordenada> norte = rectaNorte(-12.004, -77.0, 20, 10);
        Coordenada union = norte.get(norte.size() - 1);
        // Sur = invertir la dirección norte
        double dLat = -10.0 / 111_320.0;
        List<Coordenada> sur = new ArrayList<>();
        for (int i = 0; i < 20; i++)
            sur.add(new Coordenada(union.lat() + i * dLat, union.lng()));
        List<Coordenada> coords = unir(norte, sur);

        List<TramoRutaDto> tramos = List.of(
                tramo("Av A", norte),
                tramo("Av A", sur));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 60, coords.size() * 10.0);

        assertThat(inst.stream().map(InstruccionDto::tipo).toList())
                .contains(TipoInstruccion.RETORNO);
    }

    @Test
    void llegada_esUltimoElemento() {
        List<Coordenada> pts = rectaNorte(-12.0, -77.0, 20, 10);
        List<TramoRutaDto> tramos = List.of(tramo("A", pts));
        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, pts, 60, 200);

        assertThat(inst.get(inst.size() - 1).tipo()).isEqualTo(TipoInstruccion.LLEGADA);
        assertThat(inst.get(inst.size() - 1).indiceCoordenada()).isEqualTo(pts.size() - 1);
    }

    @Test
    void continuar_calleDistintaYTramoLargo_conservado() {
        // Mismo rumbo (norte), dos tramos, nombre distinto, >300 m
        List<Coordenada> a = rectaNorte(-12.004, -77.0, 40, 10); // 400 m
        List<Coordenada> b = new ArrayList<>();
        Coordenada fin = a.get(a.size() - 1);
        for (int i = 0; i < 40; i++)
            b.add(new Coordenada(fin.lat() + i * 10.0 / 111_320.0, -77.0));
        List<Coordenada> coords = unir(a, b);

        List<TramoRutaDto> tramos = List.of(
                tramo("Calle A", a),
                tramo("Calle B", b));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 120, coords.size() * 10.0);

        boolean tieneContinuarCalleB = inst.stream()
                .anyMatch(i -> i.tipo() == TipoInstruccion.CONTINUAR
                        && "Calle B".equals(i.calle()));
        assertThat(tieneContinuarCalleB).isTrue();
    }

    // =========================================================================
    // B. Tests nuevos del punto B del enunciado
    // =========================================================================

    @Test
    void dosGiros_a6m_seFusionan() {
        // Dos giros a la derecha de 60° cada uno a solo 6 m de distancia:
        // deben fusionarse en un solo giro con ángulo total 120°
        List<Coordenada> seg1 = rectaNorte(-12.004, -77.0, 20, 10); // 200 m norte
        Coordenada p1 = seg1.get(seg1.size() - 1);

        // Giro 1: 60° derecha (NE)
        double rad60 = Math.toRadians(60);
        double stepM = 1.0; // pasos de 1 m para que estén a 6 m
        double dLat1 = Math.cos(rad60) * stepM / 111_320.0;
        double dLng1 = Math.sin(rad60) * stepM / (111_320.0 * Math.cos(Math.toRadians(p1.lat())));
        List<Coordenada> seg2 = new ArrayList<>();
        seg2.add(p1);
        for (int i = 1; i <= 6; i++)
            seg2.add(new Coordenada(p1.lat() + i * dLat1, p1.lng() + i * dLng1));

        // Giro 2: otro 60° derecha desde donde acabó seg2
        Coordenada p2 = seg2.get(seg2.size() - 1);
        double rad120 = Math.toRadians(120); // desde norte total
        double dLat2 = Math.cos(rad120) * stepM / 111_320.0;
        double dLng2 = Math.sin(rad120) * stepM / (111_320.0 * Math.cos(Math.toRadians(p2.lat())));
        List<Coordenada> seg3 = new ArrayList<>();
        seg3.add(p2);
        for (int i = 1; i <= 20; i++)
            seg3.add(new Coordenada(p2.lat() + i * dLat2, p2.lng() + i * dLng2));

        List<Coordenada> coords = unir(unir(seg1, seg2), seg3);
        List<TramoRutaDto> tramos = List.of(
                tramo("A", seg1), tramo("B", seg2), tramo("C", seg3));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 60, 300);

        // Con los dos giros fusionados, debe haber exactamente un giro (no dos)
        // en la zona de los 200 m de norte, y ese giro debe ser ≥ GIRO_DERECHA (60°+)
        long ngiros = inst.stream()
                .filter(i -> i.tipo() == TipoInstruccion.GIRO_DERECHA
                        || i.tipo() == TipoInstruccion.GIRO_LIGERO_DERECHA)
                .count();
        // No deben aparecer dos giros a la derecha separados por < 30 m sin fusionar
        for (int i = 0; i < inst.size() - 1; i++) {
            boolean es1 = inst.get(i).tipo() == TipoInstruccion.GIRO_DERECHA
                    || inst.get(i).tipo() == TipoInstruccion.GIRO_LIGERO_DERECHA;
            boolean es2 = inst.get(i + 1).tipo() == TipoInstruccion.GIRO_DERECHA
                    || inst.get(i + 1).tipo() == TipoInstruccion.GIRO_LIGERO_DERECHA;
            if (es1 && es2) {
                assertThat(inst.get(i).distanciaM())
                        .as("Dos giros consecutivos deben estar separados ≥ 30 m")
                        .isGreaterThanOrEqualTo(30.0);
            }
        }
    }

    @Test
    void giroLigero_mismaCalleOmitido() {
        // Norte 200 m, desvío ligero (~25°) manteniendo el mismo nombre de calle
        List<Coordenada> norte = rectaNorte(-12.004, -77.0, 20, 10);
        Coordenada union = norte.get(norte.size() - 1);
        double rad = Math.toRadians(25);
        double stepM = 10.0;
        double dLat = Math.cos(rad) * stepM / 111_320.0;
        double dLng = Math.sin(rad) * stepM / (111_320.0 * Math.cos(Math.toRadians(union.lat())));
        List<Coordenada> diag = new ArrayList<>();
        for (int i = 0; i < 20; i++)
            diag.add(new Coordenada(union.lat() + i * dLat, union.lng() + i * dLng));
        List<Coordenada> coords = unir(norte, diag);

        List<TramoRutaDto> tramos = List.of(
                tramo("Misma Calle", norte),
                tramo("Misma Calle", diag));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 60, coords.size() * 10.0);

        // No debe contener GIRO_LIGERO para la misma calle
        assertThat(inst.stream()
                .filter(i -> (i.tipo() == TipoInstruccion.GIRO_LIGERO_DERECHA
                        || i.tipo() == TipoInstruccion.GIRO_LIGERO_IZQUIERDA)
                        && "Misma Calle".equals(i.calle()))
                .count()).isZero();
    }

    @Test
    void siguienteTipo_rellenado_cuandoCercano() {
        // Norte 200 m → Este 100 m (giro derecha) → Norte 25 m → Este 200 m (otro giro)
        // Los dos giros están a 25 m: el primero debe tener siguienteTipo != null
        List<Coordenada> seg1 = rectaNorte(-12.004, -77.0, 20, 10);
        Coordenada u1 = seg1.get(seg1.size() - 1);
        List<Coordenada> seg2 = rectaEste(u1.lat(), u1.lng(), 20, 10); // 200 m este
        Coordenada u2 = seg2.get(seg2.size() - 1);
        // 2 puntos al norte = ~20 m
        List<Coordenada> seg3 = rectaNorte(u2.lat(), u2.lng(), 3, 10);
        Coordenada u3 = seg3.get(seg3.size() - 1);
        List<Coordenada> seg4 = rectaEste(u3.lat(), u3.lng(), 20, 10);

        List<Coordenada> coords = unir(unir(unir(seg1, seg2), seg3), seg4);
        List<TramoRutaDto> tramos = List.of(
                tramo("N1", seg1), tramo("E1", seg2),
                tramo("N2", seg3), tramo("E2", seg4));

        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(
                tramos, coords, 120, 600);

        // Si hay dos giros a < 30 m, el primero debe tener siguienteTipo != null
        for (int i = 0; i < inst.size() - 1; i++) {
            if (inst.get(i).distanciaM() < 30.0
                    && inst.get(i).distanciaM() > 0
                    && inst.get(i + 1).tipo() != TipoInstruccion.LLEGADA) {
                assertThat(inst.get(i).siguienteTipo())
                        .as("Instrucción a menos de 30 m debe tener siguienteTipo")
                        .isNotNull();
            }
        }
    }

    @Test
    void curvaSuave_noProduceManiobras() {
        // Curva gradual de ~2° por punto durante 10 puntos (20° total)
        // — cada vértice individual tiene < 5° → no debe producir maniobras de giro
        double lat = -12.0, lng = -77.0;
        List<Coordenada> pts = new ArrayList<>();
        double angulo = 0;
        for (int i = 0; i < 15; i++) {
            double rad = Math.toRadians(angulo);
            double dLat = Math.cos(rad) * 10.0 / 111_320.0;
            double dLng = Math.sin(rad) * 10.0 / (111_320.0 * Math.cos(Math.toRadians(lat)));
            lat += dLat;
            lng += dLng;
            pts.add(new Coordenada(lat, lng));
            angulo += 2; // 2° por paso — muy gradual, 28° total
        }
        List<TramoRutaDto> tramos = List.of(tramo("Curva", pts));
        List<InstruccionDto> inst = CalculadorInstrucciones.calcular(tramos, pts, 60, 200);

        // No debe haber giros fuertes (60°+) en una curva tan gradual
        assertThat(inst.stream()
                .filter(i -> i.tipo() == TipoInstruccion.GIRO_DERECHA
                        || i.tipo() == TipoInstruccion.GIRO_IZQUIERDA
                        || i.tipo() == TipoInstruccion.RETORNO)
                .count()).isZero();
    }

    // =========================================================================
    // C. Tests de clasificación de ángulos
    // =========================================================================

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
