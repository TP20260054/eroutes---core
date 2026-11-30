package tp20260054.eroutes.recalculo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tp20260054.eroutes.eventos.RegistroEventosActivos;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.navegacion.DisparadorRecalculo;
import tp20260054.eroutes.navegacion.Navegacion;
import tp20260054.eroutes.navegacion.NavegacionRepository;
import tp20260054.eroutes.navegacion.Recalculo;
import tp20260054.eroutes.navegacion.RecalculoRepository;
import tp20260054.eroutes.recalculo.dto.RecalculoHistorialDto;
import tp20260054.eroutes.routing.costo.CostoPreset;
import tp20260054.eroutes.routing.costo.CostoPresetFactory;
import tp20260054.eroutes.routing.costo.PesosPreset;
import tp20260054.eroutes.routing.costo.PresetProperties;
import tp20260054.eroutes.routing.costo.ReferenciaRuta;
import tp20260054.eroutes.routing.costo.SnapshotEventos;
import tp20260054.eroutes.routing.dto.ExtremoRutaDto;
import tp20260054.eroutes.routing.dto.MetricasRutaDto;
import tp20260054.eroutes.routing.dto.PerfilResumenDto;
import tp20260054.eroutes.routing.dto.RutaDto;
import tp20260054.eroutes.routing.graph.GrafoEnMemoria;
import tp20260054.eroutes.routing.graph.GrafoEnMemoria.AristaRaw;
import tp20260054.eroutes.routing.graph.GrafoEnMemoria.NodoRaw;
import tp20260054.eroutes.routing.graph.GrafoProvider;
import tp20260054.eroutes.routing.service.ReferenciaRutaService;
import tp20260054.eroutes.routing.service.RutaBuilder;
import tp20260054.eroutes.usuarios.TipoVehiculo;
import tp20260054.eroutes.usuarios.Usuario;
import tp20260054.eroutes.usuarios.UsuarioRepository;
import tp20260054.eroutes.usuarios.Vehiculo;
import tp20260054.eroutes.usuarios.VehiculoRepository;

/**
 * {@link NavegacionService} con un grafo sintético de dos nodos (A* real), almacén de sesiones
 * real y repositorios simulados en memoria. Sin Spring ni base de datos.
 */
class NavegacionServiceTest {

    private static final double LAT_A = -12.0950, LNG_A = -77.0300;
    private static final double LAT_B = -12.0941, LNG_B = -77.0300; // ~100 m al norte

    private NavegacionRepository navegacionRepo;
    private RecalculoRepository recalculoRepo;
    private SesionNavegacionStore store;
    private NavegacionService service;
    private final Map<Long, Navegacion> bd = new ConcurrentHashMap<>();

    @BeforeEach
    void setup() throws Exception {
        UsuarioRepository usuarioRepo = mock(UsuarioRepository.class);
        VehiculoRepository vehiculoRepo = mock(VehiculoRepository.class);
        navegacionRepo = mock(NavegacionRepository.class);
        recalculoRepo = mock(RecalculoRepository.class);
        GrafoProvider grafoProvider = mock(GrafoProvider.class);
        ReferenciaRutaService referenciaService = mock(ReferenciaRutaService.class);
        CostoPresetFactory costoPresetFactory = mock(CostoPresetFactory.class);
        PresetProperties presetProps = mock(PresetProperties.class);
        RutaBuilder rutaBuilder = mock(RutaBuilder.class);
        RegistroEventosActivos registroEventos = mock(RegistroEventosActivos.class);
        RecalculoService recalculoService = mock(RecalculoService.class);
        store = new SesionNavegacionStore(120, 3, java.time.Clock.systemUTC());
        RecalculoProperties recalculoProps = new RecalculoProperties(
                30, 2, 120, 500, 15, 1000, 300, 5, 1000.0, 5000.0,
                0.05, "AI", true, new RecalculoProperties.Modelo(""));

        // Usuario 10 con vehículo activo
        Vehiculo v = new Vehiculo();
        v.setId(5L);
        v.setModelo("M1");
        v.setTipo(TipoVehiculo.BICIMOTO);
        v.setVelocidadMaximaKmh(45);
        Usuario u = new Usuario();
        u.setId(10L);
        u.setVehiculoActivo(v);
        when(usuarioRepo.findByIdConVehiculoActivo(anyLong())).thenReturn(Optional.of(u));

        // Grafo sintético A <-> B
        double[][] ab = {{LAT_A, LNG_A}, {LAT_B, LNG_B}};
        double[][] ba = {{LAT_B, LNG_B}, {LAT_A, LNG_A}};
        GrafoEnMemoria grafo = GrafoEnMemoria.construir(
                List.of(new NodoRaw(1, LAT_A, LNG_A, null), new NodoRaw(2, LAT_B, LNG_B, null)),
                List.of(new AristaRaw(1, 2, 11L, "Av. A", "residential", 100, null, true, false, false, ab),
                        new AristaRaw(2, 1, 11L, "Av. A", "residential", 100, null, true, false, false, ba)),
                Set.of());
        when(grafoProvider.obtenerPorCategoria(anyString())).thenReturn(grafo);
        when(referenciaService.calcular(any(), anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new ReferenciaRuta(60, 100, 0));
        CostoPreset costo = mock(CostoPreset.class);
        when(costo.costo(any(), any())).thenReturn(1.0);
        when(costoPresetFactory.crear(any(), any(), any(), any())).thenReturn(costo);
        when(presetProps.de(any())).thenReturn(new PesosPreset(0.55, 0.15, 0.10, 0.10, 0.10));
        when(registroEventos.instantanea()).thenReturn(SnapshotEventos.VACIO);
        Coordenada c = new Coordenada(LAT_A, LNG_A);
        when(rutaBuilder.construir(any(), any(), any(), anyString(), anyDouble(), anyDouble(), anyInt(),
                anyDouble(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(new RutaDto("RAPIDA", new PerfilResumenDto("M1", "BICIMOTO", 45),
                        new ExtremoRutaDto(c, c, 0), new ExtremoRutaDto(c, c, 0), 100, 20,
                        new MetricasRutaDto(0.25, 0, 0, 0, 1), List.of(c), List.of(), List.of()));

        // "BD" de navegaciones en memoria
        AtomicLong ids = new AtomicLong();
        when(navegacionRepo.save(any(Navegacion.class))).thenAnswer(inv -> {
            Navegacion n = inv.getArgument(0);
            if (n.getId() == null) n.setId(ids.incrementAndGet());
            bd.put(n.getId(), n);
            return n;
        });
        when(navegacionRepo.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(bd.get((Long) inv.getArgument(0))));

        service = new NavegacionService(usuarioRepo, vehiculoRepo, navegacionRepo, recalculoRepo,
                grafoProvider, referenciaService, costoPresetFactory, presetProps, rutaBuilder,
                store, registroEventos, recalculoProps, recalculoService, new ObjectMapper());
        var f1 = NavegacionService.class.getDeclaredField("maxSnapM");
        f1.setAccessible(true); f1.setInt(service, 200);
        var f2 = NavegacionService.class.getDeclaredField("margenZonaM");
        f2.setAccessible(true); f2.setDouble(service, 1500.0);
    }

    private long iniciar() {
        return service.iniciar(10L, LAT_A, LNG_A, LAT_B, LNG_B, null, null, null).navegacionId();
    }

    // =========================================================================
    // B2: límite de sesiones por usuario
    // =========================================================================

    @Test
    void iniciar_cuartaSesionDelUsuario_cierraLaMasAntiguaEnMemoriaYEnBd() {
        long n1 = iniciar(), n2 = iniciar(), n3 = iniciar();
        assertThat(bd.values()).allMatch(n -> n.getFinalizadaEn() == null);

        long n4 = iniciar();

        assertThat(service.obtenerSesion(n1, 10L)).isEmpty();
        assertThat(service.obtenerSesion(n2, 10L)).isPresent();
        assertThat(service.obtenerSesion(n3, 10L)).isPresent();
        assertThat(service.obtenerSesion(n4, 10L)).isPresent();
        assertThat(bd.get(n1).getFinalizadaEn()).as("la más antigua queda cerrada en BD").isNotNull();
        assertThat(bd.get(n2).getFinalizadaEn()).isNull();
        assertThat(bd.get(n4).getFinalizadaEn()).isNull();
    }

    // =========================================================================
    // B3: orden de muestras
    // =========================================================================

    @Test
    void esMuestraAtrasada_segunLaUltimaAceptadaDeLaSesion() {
        long id = iniciar();
        assertThat(service.esMuestraAtrasada(id, 10L, 2_000L)).isFalse();
        assertThat(service.esMuestraAtrasada(id, 10L, 1_000L)).isTrue();
        assertThat(service.esMuestraAtrasada(id, 10L, 2_000L)).isFalse();
        assertThat(service.esMuestraAtrasada(id, 10L, 3_000L)).isFalse();
    }

    @Test
    void esMuestraAtrasada_sinSesion_false() {
        assertThat(service.esMuestraAtrasada(999L, 10L, 1_000L)).isFalse();
    }

    // =========================================================================
    // B4: historial de recálculos
    // =========================================================================

    private static Recalculo recalculo(long id, OffsetDateTime creado, short accion, boolean respaldo) {
        Recalculo r = new Recalculo();
        r.setId(id);
        r.setCreadoEn(creado);
        r.setDisparador(DisparadorRecalculo.REROUTE);
        r.setAccion(accion);
        r.setConfiguracion("AI");
        r.setUsoRespaldo(respaldo);
        r.setMotivoRespaldo(respaldo ? MotivoRespaldo.MODELO_NO_DISPONIBLE.name() : null);
        r.setCostoAnterior(1.2);
        r.setCostoNuevo(accion == 0 ? null : 1.0);
        r.setExito(true);
        r.setMensaje("m" + id);
        r.setPolicyVersion("v");
        return r;
    }

    @Test
    void historial_delDueno_ordenadoPorFechaConAccionComoEnum() {
        long id = iniciar();
        OffsetDateTime t0 = OffsetDateTime.of(2026, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        when(recalculoRepo.findByNavegacionIdOrderByCreadoEnAsc(id)).thenReturn(List.of(
                recalculo(3, t0.plusSeconds(60), (short) 2, false),
                recalculo(1, t0, (short) 0, true),
                recalculo(2, t0, (short) 1, false)));

        List<RecalculoHistorialDto> h = service.historialRecalculos(id, 10L);

        assertThat(h).extracting(RecalculoHistorialDto::id).containsExactly(1L, 2L, 3L);
        assertThat(h).extracting(RecalculoHistorialDto::accion)
                .containsExactly(Accion.MANTENER, Accion.RECALCULAR_VIGENTE, Accion.RECALCULAR_SEGURA);
        RecalculoHistorialDto primero = h.get(0);
        assertThat(primero.creadoEn()).isEqualTo(t0);
        assertThat(primero.disparador()).isEqualTo(DisparadorRecalculo.REROUTE);
        assertThat(primero.configuracion()).isEqualTo("AI");
        assertThat(primero.usoRespaldo()).isTrue();
        assertThat(primero.motivoRespaldo()).isEqualTo("MODELO_NO_DISPONIBLE");
        assertThat(primero.costoAnterior()).isEqualTo(1.2);
        assertThat(primero.costoNuevo()).isNull();
        assertThat(primero.exito()).isTrue();
        assertThat(primero.mensaje()).isEqualTo("m1");
    }

    @Test
    void historial_deOtroUsuario_404() {
        long id = iniciar();
        assertThatThrownBy(() -> service.historialRecalculos(id, 99L))
                .isInstanceOf(NavegacionNoEncontradaException.class);
    }

    @Test
    void historial_navegacionInexistente_404() {
        assertThatThrownBy(() -> service.historialRecalculos(12345L, 10L))
                .isInstanceOf(NavegacionNoEncontradaException.class);
    }

    @Test
    void historial_navegacionFinalizada_sigueDisponibleParaElDueno() {
        long id = iniciar();
        service.finalizar(id, 10L);
        when(recalculoRepo.findByNavegacionIdOrderByCreadoEnAsc(id)).thenReturn(List.of());
        assertThat(service.historialRecalculos(id, 10L)).isEmpty();
        assertThat(ConfiguracionNavegacion.AI).isEqualTo(bd.get(id).getConfiguracion());
    }
}
