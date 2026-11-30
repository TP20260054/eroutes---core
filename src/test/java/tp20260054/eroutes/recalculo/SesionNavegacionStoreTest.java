package tp20260054.eroutes.recalculo;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;

import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.routing.costo.Preset;
import tp20260054.eroutes.vehiculo.PerfilVehiculo;

/**
 * Tests unitarios de {@link SesionNavegacionStore}. Sin Spring ni base de datos.
 */
class SesionNavegacionStoreTest {

    private static PerfilVehiculo perfil() {
        return new PerfilVehiculo("M", "BICIMOTO", 45, "AUTOMOTOR_MENOR_L", false, List.of());
    }

    private static SesionNavegacion sesion(long navId, long usuarioId) {
        return new SesionNavegacion(navId, usuarioId, perfil(),
                ConfiguracionNavegacion.AI, Preset.RAPIDA, List.of());
    }

    private SesionNavegacionStore store() {
        return new SesionNavegacionStore();
    }

    @Test
    void guardarYRecuperar_mismoUsuario_presente() {
        SesionNavegacionStore s = store();
        s.guardar(sesion(1L, 10L));
        assertThat(s.obtener(1L, 10L)).isPresent();
    }

    @Test
    void recuperar_usuarioAjeno_vacio() {
        SesionNavegacionStore s = store();
        s.guardar(sesion(1L, 10L));
        assertThat(s.obtener(1L, 99L)).isEmpty();
    }

    @Test
    void recuperar_sesionInexistente_vacio() {
        SesionNavegacionStore s = store();
        assertThat(s.obtener(999L, 10L)).isEmpty();
    }

    @Test
    void eliminar_sesionDesaparece() {
        SesionNavegacionStore s = store();
        s.guardar(sesion(1L, 10L));
        s.eliminar(1L);
        assertThat(s.obtener(1L, 10L)).isEmpty();
    }

    @Test
    void purgar_sesionReciente_noEliminada() {
        // Este test solo verifica que guardar+obtener funciona inmediatamente después.
        // El comportamiento de expiración depende del campo @Value y se cubre por el
        // contexto Spring (EroutesApplicationTests).
        SesionNavegacionStore s = store();
        s.guardar(sesion(1L, 10L));
        assertThat(s.obtener(1L, 10L)).isPresent();
    }

    // =========================================================================
    // B2: expiración por inactividad (TTL), límite por usuario y concurrencia
    // =========================================================================

    /** Reloj controlable para simular el paso del tiempo sin dormir. */
    static final class RelojMutable extends Clock {
        private volatile Instant ahora = Instant.parse("2026-01-01T12:00:00Z");
        void avanzar(Duration d) { ahora = ahora.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    @Test
    void ttl_sesionInactivaMasDe120min_seExpulsaAlAcceder() {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, reloj);
        s.guardar(sesion(1L, 10L));

        reloj.avanzar(Duration.ofMinutes(119));
        assertThat(s.obtener(1L, 10L)).as("dentro del TTL").isPresent();

        // El acceso anterior renovó la actividad: 119 min más siguen dentro del TTL
        reloj.avanzar(Duration.ofMinutes(119));
        assertThat(s.obtener(1L, 10L)).isPresent();

        reloj.avanzar(Duration.ofMinutes(121));
        assertThat(s.obtener(1L, 10L)).as("expirada").isEmpty();
        assertThat(s.cantidad()).as("se eliminó del mapa al acceder").isZero();
    }

    @Test
    void ttl_accesoDeUsuarioAjeno_noRenuevaActividad() {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, reloj);
        s.guardar(sesion(1L, 10L));
        reloj.avanzar(Duration.ofMinutes(100));
        assertThat(s.obtener(1L, 99L)).isEmpty();
        reloj.avanzar(Duration.ofMinutes(30));
        assertThat(s.obtener(1L, 10L)).isEmpty();
    }

    @Test
    void ttl_configurable() {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(5, 3, reloj);
        s.guardar(sesion(1L, 10L));
        reloj.avanzar(Duration.ofMinutes(6));
        assertThat(s.obtener(1L, 10L)).isEmpty();
    }

    @Test
    void purgaProgramada_eliminaSoloLasInactivas() {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, reloj);
        s.guardar(sesion(1L, 10L));
        s.guardar(sesion(2L, 20L));
        reloj.avanzar(Duration.ofMinutes(90));
        s.obtener(2L, 20L);                       // la 2 sigue activa
        reloj.avanzar(Duration.ofMinutes(31));    // la 1 lleva 121 min sin actividad

        s.purgarExpiradas();

        assertThat(s.cantidad()).isEqualTo(1);
        assertThat(s.obtener(2L, 20L)).isPresent();
        assertThat(s.obtener(1L, 10L)).isEmpty();
    }

    @Test
    void purgaProgramada_conMuchasSesionesExpiradas_noDejaFugas() {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, reloj);
        for (long id = 1; id <= 3000; id++) s.guardar(sesion(id, id)); // un usuario por sesión
        assertThat(s.cantidad()).isEqualTo(3000);
        reloj.avanzar(Duration.ofMinutes(121));
        s.purgarExpiradas();
        assertThat(s.cantidad()).isZero();
    }

    @Test
    void limitePorUsuario_alIniciarLaCuarta_seCierraLaMasAntigua() {
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, new RelojMutable());
        assertThat(s.guardar(sesion(1L, 10L))).isEmpty();
        assertThat(s.guardar(sesion(2L, 10L))).isEmpty();
        assertThat(s.guardar(sesion(3L, 10L))).isEmpty();
        s.guardar(sesion(50L, 20L));               // otro usuario: no cuenta

        List<Long> expulsadas = s.guardar(sesion(4L, 10L));

        assertThat(expulsadas).containsExactly(1L);
        assertThat(s.obtener(1L, 10L)).isEmpty();
        assertThat(s.obtener(2L, 10L)).isPresent();
        assertThat(s.obtener(3L, 10L)).isPresent();
        assertThat(s.obtener(4L, 10L)).isPresent();
        assertThat(s.obtener(50L, 20L)).isPresent();
    }

    @Test
    void limitePorUsuario_configurable() {
        SesionNavegacionStore s = new SesionNavegacionStore(120, 1, new RelojMutable());
        s.guardar(sesion(1L, 10L));
        assertThat(s.guardar(sesion(2L, 10L))).containsExactly(1L);
        assertThat(s.cantidad()).isEqualTo(1);
    }

    @Test
    void limitePorUsuario_lasExpiradasNoCuentanNiSeReportan() {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, reloj);
        s.guardar(sesion(1L, 10L));
        s.guardar(sesion(2L, 10L));
        reloj.avanzar(Duration.ofMinutes(121));
        s.guardar(sesion(3L, 10L));
        s.guardar(sesion(4L, 10L));
        assertThat(s.guardar(sesion(5L, 10L))).isEmpty();
        assertThat(s.cantidad()).isEqualTo(3);
    }

    @Test
    void limitePorUsuario_reGuardarLaMismaSesion_noLaExpulsa() {
        SesionNavegacionStore s = new SesionNavegacionStore(120, 1, new RelojMutable());
        SesionNavegacion x = sesion(1L, 10L);
        s.guardar(x);
        assertThat(s.guardar(x)).isEmpty();
        assertThat(s.obtener(1L, 10L)).containsSame(x);
    }

    @Test
    void propiedadesInvalidas_fallanAlConstruir() {
        assertThatThrownBy(() -> new SesionNavegacionStore(0, 3, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SesionNavegacionStore(120, 0, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void concurrencia_altasSimultaneasDelMismoUsuario_respetanElLimite() throws Exception {
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, new RelojMutable());
        int altas = 200;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<List<Long>>> futuros = new ArrayList<>();
        for (long id = 1; id <= altas; id++) {
            long navId = id;
            futuros.add(pool.submit(() -> { salida.await(); return s.guardar(sesion(navId, 10L)); }));
        }
        salida.countDown();
        List<Long> expulsadas = Collections.synchronizedList(new ArrayList<>());
        for (Future<List<Long>> f : futuros) expulsadas.addAll(f.get(10, TimeUnit.SECONDS));
        pool.shutdown();

        assertThat(s.cantidad()).isEqualTo(3);
        assertThat(expulsadas).hasSize(altas - 3).doesNotHaveDuplicates();
    }

    @Test
    void concurrencia_purgaMientrasLlegaPosicion_noPierdeLaSesionActiva() throws Exception {
        RelojMutable reloj = new RelojMutable();
        SesionNavegacionStore s = new SesionNavegacionStore(120, 3, reloj);
        s.guardar(sesion(1L, 10L));
        for (long id = 100; id < 200; id++) s.guardar(sesion(id, id)); // sesiones que expirarán
        reloj.avanzar(Duration.ofMinutes(119));
        s.obtener(1L, 10L);                                           // la 1 sigue activa
        reloj.avanzar(Duration.ofMinutes(2));                         // las demás expiran

        AtomicBoolean fin = new AtomicBoolean(false);
        AtomicInteger perdidas = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(5);
        List<Future<?>> tareas = new ArrayList<>();
        for (int t = 0; t < 4; t++) {
            tareas.add(pool.submit(() -> {
                while (!fin.get()) {
                    if (s.obtener(1L, 10L).isEmpty()) perdidas.incrementAndGet();
                }
            }));
        }
        tareas.add(pool.submit(() -> { for (int i = 0; i < 2000; i++) s.purgarExpiradas(); }));
        tareas.get(4).get(20, TimeUnit.SECONDS);
        fin.set(true);
        for (Future<?> f : tareas) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(perdidas.get()).isZero();
        assertThat(s.cantidad()).isEqualTo(1);
    }

    // =========================================================================
    // B3: orden de muestras y último progreso en la sesión
    // =========================================================================

    @Test
    void aceptarMuestra_rechazaSoloLasAnteriores() {
        SesionNavegacion x = sesion(1L, 10L);
        assertThat(x.aceptarMuestra(1_000L)).isTrue();
        assertThat(x.aceptarMuestra(1_000L)).as("mismo timestamp: se acepta").isTrue();
        assertThat(x.aceptarMuestra(999L)).isFalse();
        assertThat(x.aceptarMuestra(2_000L)).isTrue();
        assertThat(x.aceptarMuestra(1_500L)).isFalse();
    }

    @Test
    void registrarProgreso_conservaElDeLaMuestraMasReciente() {
        SesionNavegacion x = sesion(1L, 10L);
        ProgresoDto p1 = new ProgresoDto(false, 1, 900, 90, 1);
        ProgresoDto p2 = new ProgresoDto(false, 2, 800, 80, 1);
        assertThat(x.ultimoProgreso()).isNull();
        x.registrarProgreso(2_000L, p2);
        x.registrarProgreso(1_000L, p1);   // llega tarde: no pisa al más reciente
        x.registrarProgreso(3_000L, null); // null no borra
        assertThat(x.ultimoProgreso()).isEqualTo(p2);
    }
}
