package tp20260054.eroutes.recalculo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.navegacion.DisparadorRecalculo;
import tp20260054.eroutes.recalculo.dto.NavegacionIniciadaDto;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.recalculo.dto.RecalculoHistorialDto;
import tp20260054.eroutes.recalculo.dto.RecalculoDetalleDto;
import tp20260054.eroutes.recalculo.dto.RecalculoManualDto;
import tp20260054.eroutes.recalculo.dto.RespuestaPosicionDto;
import tp20260054.eroutes.routing.costo.Preset;
import tp20260054.eroutes.routing.dto.ExtremoRutaDto;
import tp20260054.eroutes.routing.dto.MetricasRutaDto;
import tp20260054.eroutes.routing.dto.PerfilResumenDto;
import tp20260054.eroutes.routing.dto.RutaDto;
import tp20260054.eroutes.seguridad.JwtConfig;
import tp20260054.eroutes.seguridad.JwtService;
import tp20260054.eroutes.seguridad.SecurityConfig;
import tp20260054.eroutes.seguridad.TestSecurityConfig;

@WebMvcTest(NavegacionController.class)
@Import({SecurityConfig.class, JwtConfig.class, TestSecurityConfig.class})
@TestPropertySource(properties = {
        "eroutes.seguridad.jwt-secreto=test-secret-32bytes-para-pruebas-1234",
        "eroutes.seguridad.jwt-expiracion-horas=1",
        "eroutes.recalculo.umbral-desvio-m=30",
        "eroutes.recalculo.muestras-desvio=2",
        "eroutes.recalculo.sesion-ttl-min=120",
        "eroutes.recalculo.umbral-bloqueo-m=500",
        "eroutes.recalculo.cooldown-s=15",
        "eroutes.recalculo.limite-inferencia-ms=1000",
        "eroutes.recalculo.ventana-recalculos-s=300",
        "eroutes.recalculo.max-recalculos-norm=5",
        "eroutes.recalculo.dist-evento-max-m=1000",
        "eroutes.recalculo.long-restante-max-m=5000",
        "eroutes.recalculo.epsilon-mejora=0.05",
        "eroutes.recalculo.configuracion-defecto=AI",
        "eroutes.recalculo.permitir-configuracion-en-solicitud=true",
        "eroutes.recalculo.modelo.ruta="
})
class NavegacionControllerTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean NavegacionService navService;
    @MockitoBean RecalculoService recalculoService;
    @MockitoBean RecalculoProperties props;
    @MockitoBean JwtService jwtService;
    @MockitoBean ProgresoService progresoService;

    // =========================================================================
    // Helpers
    // =========================================================================

    private static RutaDto rutaFake() {
        Coordenada c = new Coordenada(-12.09, -77.02);
        return new RutaDto("RAPIDA",
                new PerfilResumenDto("M", "BICIMOTO", 45),
                new ExtremoRutaDto(c, c, 0), new ExtremoRutaDto(c, c, 0),
                1200.0, 180.0,
                new MetricasRutaDto(0.3, 0, 0, 0, 5.0),
                List.of(c), List.of(), List.of());
    }

    private static final String BODY_INICIAR = """
            {
              "origen":  {"lat": -12.0907, "lng": -77.0207},
              "destino": {"lat": -12.1012, "lng": -77.0347}
            }
            """;

    private static final String BODY_POSICION = """
            {"lat": -12.0910, "lng": -77.0210, "velocidadKmh": 20.0}
            """;

    // =========================================================================
    // POST /api/v1/navigations
    // =========================================================================

    @Test
    void iniciar_sinToken_401() throws Exception {
        mockMvc.perform(post("/api/v1/navigations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_INICIAR))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void iniciar_valido_201() throws Exception {
        when(props.permitirConfiguracionEnSolicitud()).thenReturn(true);
        when(navService.iniciar(anyLong(), anyDouble(), anyDouble(),
                anyDouble(), anyDouble(), isNull(), isNull(), isNull()))
                .thenReturn(new NavegacionIniciadaDto(
                        42L, rutaFake(), Preset.RAPIDA,
                        JsonNodeFactory.instance.objectNode(),
                        ConfiguracionNavegacion.AI));

        mockMvc.perform(post("/api/v1/navigations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_INICIAR))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.navegacionId").value(42))
                .andExpect(jsonPath("$.preset").value("RAPIDA"))
                .andExpect(jsonPath("$.configuracion").value("AI"))
                .andExpect(jsonPath("$.ruta.distanciaM").value(1200.0));
    }

    @Test
    void iniciar_latInvalida_400() throws Exception {
        String body = """
                {"origen": {"lat": 999, "lng": -77.02},
                 "destino": {"lat": -12.10, "lng": -77.03}}
                """;
        mockMvc.perform(post("/api/v1/navigations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void iniciar_origenFaltante_400() throws Exception {
        mockMvc.perform(post("/api/v1/navigations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destino\": {\"lat\": -12.10, \"lng\": -77.03}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void iniciar_sinRutaDisponible_lanzaSinCamino_404() throws Exception {
        when(props.permitirConfiguracionEnSolicitud()).thenReturn(false);
        when(navService.iniciar(anyLong(), anyDouble(), anyDouble(),
                anyDouble(), anyDouble(), isNull(), isNull(), isNull()))
                .thenThrow(new tp20260054.eroutes.routing.service.SinCaminoException(
                        "Sin camino disponible"));

        mockMvc.perform(post("/api/v1/navigations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_INICIAR))
                .andExpect(status().isNotFound());
    }

    @Test
    void iniciar_configFlag_deshabilitado_400() throws Exception {
        // La prop devuelve false → la config en body → 400
        when(props.permitirConfiguracionEnSolicitud()).thenReturn(false);

        String body = """
                {
                  "origen":  {"lat": -12.0907, "lng": -77.0207},
                  "destino": {"lat": -12.1012, "lng": -77.0347},
                  "configuracion": "RULE"
                }
                """;
        mockMvc.perform(post("/api/v1/navigations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    // =========================================================================
    // POST /api/v1/navigations/{id}/position
    // =========================================================================

    @Test
    void posicion_sinToken_401() throws Exception {
        mockMvc.perform(post("/api/v1/navigations/1/position")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void posicion_sinDisparador_200_recalculoNull() throws Exception {
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(RecalculoService.ResultadoPosicion.soloAledanos(List.of()));

        mockMvc.perform(post("/api/v1/navigations/1/position")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recalculo").doesNotExist());
    }

    @Test
    void posicion_conRecalculo_200_devuelveDetalle() throws Exception {
        var detalle = new RecalculoDetalleDto(
                DisparadorRecalculo.REROUTE, Accion.RECALCULAR_VIGENTE,
                false, "Recalculando...", rutaFake(), true, 45L);
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new RecalculoService.ResultadoPosicion(
                        List.of(), true, DisparadorRecalculo.REROUTE,
                        Accion.RECALCULAR_VIGENTE, false,
                        "Recalculando...", rutaFake(), true, 45L, 5.0, false));

        mockMvc.perform(post("/api/v1/navigations/1/position")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recalculo.disparador").value("REROUTE"))
                .andExpect(jsonPath("$.recalculo.accion").value("RECALCULAR_VIGENTE"))
                .andExpect(jsonPath("$.recalculo.exito").value(true));
    }

    @Test
    void posicion_sesionAjena_404() throws Exception {
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new NavegacionNoEncontradaException("No encontrada"));

        mockMvc.perform(post("/api/v1/navigations/99/position")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isNotFound());
    }

    @Test
    void posicion_velNegativa_400() throws Exception {
        String body = """
                {"lat": -12.09, "lng": -77.02, "velocidadKmh": -5.0}
                """;
        mockMvc.perform(post("/api/v1/navigations/1/position")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    // =========================================================================
    // POST /api/v1/navigations/{id}/recalculations
    // =========================================================================

    @Test
    void recalculoManual_sinToken_401() throws Exception {
        mockMvc.perform(post("/api/v1/navigations/1/recalculations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void recalculoManual_exitoso_200() throws Exception {
        when(navService.recalcularManual(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new RecalculoManualDto(true, null, rutaFake()));

        mockMvc.perform(post("/api/v1/navigations/1/recalculations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exito").value(true))
                .andExpect(jsonPath("$.nuevaRuta.distanciaM").value(1200.0));
    }

    @Test
    void recalculoManual_sesionAjena_404() throws Exception {
        when(navService.recalcularManual(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new NavegacionNoEncontradaException("No encontrada"));

        mockMvc.perform(post("/api/v1/navigations/1/recalculations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isNotFound());
    }

    @Test
    void recalculoManual_sinRuta_200_exitoFalse() throws Exception {
        when(navService.recalcularManual(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new RecalculoManualDto(false, "Sin alternativa", null));

        mockMvc.perform(post("/api/v1/navigations/1/recalculations")
                        .with(jwt().jwt(j -> j.subject("1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_POSICION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exito").value(false))
                .andExpect(jsonPath("$.nuevaRuta").doesNotExist());
    }

    // =========================================================================
    // POST /api/v1/navigations/{id}/finish
    // =========================================================================

    @Test
    void finish_sinToken_401() throws Exception {
        mockMvc.perform(post("/api/v1/navigations/1/finish"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void finish_exitoso_204() throws Exception {
        mockMvc.perform(post("/api/v1/navigations/1/finish")
                        .with(jwt().jwt(j -> j.subject("1"))))
                .andExpect(status().isNoContent());

        org.mockito.Mockito.verify(navService).finalizar(1L, 1L);
    }

    @Test
    void finish_idempotente_204() throws Exception {
        // Llamar dos veces: ambas deben dar 204
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/navigations/1/finish")
                            .with(jwt().jwt(j -> j.subject("1"))))
                    .andExpect(status().isNoContent());
        }
    }

    @Test
    void finish_ajeno_404() throws Exception {
        org.mockito.Mockito.doThrow(new NavegacionNoEncontradaException("No encontrada"))
                .when(navService).finalizar(99L, 1L);

        mockMvc.perform(post("/api/v1/navigations/99/finish")
                        .with(jwt().jwt(j -> j.subject("1"))))
                .andExpect(status().isNotFound());
    }

    // =========================================================================
    // B3: robustez de la entrada en /position y /recalculations
    // =========================================================================

    private org.springframework.test.web.servlet.ResultActions enviar(String ruta, String body)
            throws Exception {
        return mockMvc.perform(post("/api/v1/navigations/1/" + ruta)
                .with(jwt().jwt(j -> j.subject("1")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
            "position       | {\"lat\": 90.01, \"lng\": -77.02, \"velocidadKmh\": 10}   | lat debe estar entre -90 y 90",
            "position       | {\"lat\": -90.5, \"lng\": -77.02, \"velocidadKmh\": 10}   | lat debe estar entre -90 y 90",
            "position       | {\"lat\": -12.09, \"lng\": 180.1, \"velocidadKmh\": 10}   | lng debe estar entre -180 y 180",
            "position       | {\"lat\": -12.09, \"lng\": -181, \"velocidadKmh\": 10}    | lng debe estar entre -180 y 180",
            "position       | {\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 200.5} | velocidadKmh debe estar entre 0 y 200",
            "position       | {\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": -0.1} | velocidadKmh debe estar entre 0 y 200",
            "position       | {\"lat\": \"NaN\", \"lng\": -77.02, \"velocidadKmh\": 10} | lat debe ser un número finito",
            "position       | {\"lat\": -12.09, \"lng\": \"-Infinity\", \"velocidadKmh\": 10} | lng debe ser un número finito",
            "position       | {\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 1e400} | velocidadKmh debe ser un número finito",
            "position       | {\"lng\": -77.02, \"velocidadKmh\": 10}                  | lat, lng y velocidadKmh son obligatorios",
            "recalculations | {\"lat\": 91, \"lng\": -77.02, \"velocidadKmh\": 10}      | lat debe estar entre -90 y 90",
            "recalculations | {\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 250} | velocidadKmh debe estar entre 0 y 200",
            "recalculations | {\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": \"NaN\"} | velocidadKmh debe ser un número finito",
            "recalculations | {\"lat\": -12.09, \"lng\": \"Infinity\", \"velocidadKmh\": 10} | lng debe ser un número finito",
    })
    void muestraInvalida_400_problemDetailEnEspanol(String ruta, String body, String detalle)
            throws Exception {
        enviar(ruta, body)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Muestra inválida"))
                .andExpect(jsonPath("$.detail").value(detalle))
                .andExpect(jsonPath("$.status").value(400));
        org.mockito.Mockito.verifyNoInteractions(recalculoService);
        org.mockito.Mockito.verify(navService, org.mockito.Mockito.never())
                .recalcularManual(anyLong(), anyLong(), anyDouble(), anyDouble(), anyDouble());
    }

    @ParameterizedTest
    @CsvSource({"position", "recalculations"})
    void nanLiteral_jsonInvalido_400_problemDetail(String ruta) throws Exception {
        enviar(ruta, "{\"lat\": NaN, \"lng\": -77.02, \"velocidadKmh\": 10}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Cuerpo inválido"));
        org.mockito.Mockito.verifyNoInteractions(recalculoService);
    }

    @Test
    void limitesIncluidos_200() throws Exception {
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(RecalculoService.ResultadoPosicion.soloAledanos(List.of()));
        enviar("position", "{\"lat\": -90, \"lng\": 180, \"velocidadKmh\": 200}")
                .andExpect(status().isOk());
        enviar("position", "{\"lat\": 90, \"lng\": -180, \"velocidadKmh\": 0}")
                .andExpect(status().isOk());
    }

    @Test
    void timestampAusente_usaHoraDelServidor() throws Exception {
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(RecalculoService.ResultadoPosicion.soloAledanos(List.of()));
        long antes = System.currentTimeMillis();
        enviar("position", BODY_POSICION).andExpect(status().isOk());
        long despues = System.currentTimeMillis();

        ArgumentCaptor<Long> ts = ArgumentCaptor.forClass(Long.class);
        org.mockito.Mockito.verify(navService).esMuestraAtrasada(
                org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.eq(1L), ts.capture());
        assertThat(ts.getValue()).isBetween(antes, despues);
    }

    @Test
    void timestampMasDe5MinEnElFuturo_400() throws Exception {
        long futuro = System.currentTimeMillis() + 6 * 60_000L;
        String body = "{\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 10, \"timestamp\": " + futuro + "}";
        for (String ruta : List.of("position", "recalculations")) {
            enviar(ruta, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail")
                            .value("El timestamp de la muestra está más de 5 minutos en el futuro"));
        }
        org.mockito.Mockito.verifyNoInteractions(recalculoService);
    }

    @Test
    void timestampLigeramenteEnElFuturo_seAcepta() throws Exception {
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(RecalculoService.ResultadoPosicion.soloAledanos(List.of()));
        long ts = System.currentTimeMillis() + 60_000L;
        enviar("position", "{\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 10, \"timestamp\": " + ts + "}")
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(navService).esMuestraAtrasada(1L, 1L, ts);
    }

    private SesionNavegacion sesionReal() {
        return new SesionNavegacion(1L, 1L,
                new tp20260054.eroutes.vehiculo.PerfilVehiculo("M", "BICIMOTO", 45,
                        "AUTOMOTOR_MENOR_L", false, List.of()),
                ConfiguracionNavegacion.AI, Preset.RAPIDA, List.of());
    }

    @Test
    void posicion_timestampAnteriorALaUltima_200_ignorada_conUltimoProgreso() throws Exception {
        SesionNavegacion sesion = sesionReal();
        ProgresoDto ultimo = new ProgresoDto(false, 3.5, 900.0, 120.0, 2);
        sesion.registrarProgreso(5_000L, ultimo);
        when(navService.esMuestraAtrasada(1L, 1L, 4_000L)).thenReturn(true);
        when(navService.obtenerSesion(1L, 1L)).thenReturn(Optional.of(sesion));

        enviar("position", "{\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 10, \"timestamp\": 4000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recalculo").doesNotExist())
                .andExpect(jsonPath("$.eventosAledanos").isEmpty())
                .andExpect(jsonPath("$.progreso.distanciaRestanteM").value(900.0))
                .andExpect(jsonPath("$.progreso.indiceInstruccion").value(2));
        org.mockito.Mockito.verifyNoInteractions(recalculoService);
        org.mockito.Mockito.verifyNoInteractions(progresoService);
    }

    @Test
    void posicion_valida_guardaElProgresoComoUltimaPosicionValida() throws Exception {
        SesionNavegacion sesion = sesionReal();
        sesion.setRutaDto(rutaFake());
        ProgresoDto calculado = new ProgresoDto(false, 1.0, 700.0, 90.0, 1);
        when(navService.obtenerSesion(1L, 1L)).thenReturn(Optional.of(sesion));
        when(recalculoService.procesarPosicion(anyLong(), anyLong(),
                anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(RecalculoService.ResultadoPosicion.soloAledanos(List.of()));
        when(progresoService.calcular(any(), org.mockito.ArgumentMatchers.anyBoolean(), anyDouble(),
                any(), anyDouble(), anyDouble(), any(), anyDouble(), anyDouble()))
                .thenReturn(Optional.of(calculado));

        enviar("position", "{\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 10, \"timestamp\": 7000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.progreso.distanciaRestanteM").value(700.0));
        assertThat(sesion.ultimoProgreso()).isEqualTo(calculado);
    }

    @Test
    void recalculo_timestampAnteriorALaUltima_200_sinRecalcular() throws Exception {
        when(navService.esMuestraAtrasada(1L, 1L, 4_000L)).thenReturn(true);
        enviar("recalculations", "{\"lat\": -12.09, \"lng\": -77.02, \"velocidadKmh\": 10, \"timestamp\": 4000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exito").value(false))
                .andExpect(jsonPath("$.mensaje").value(NavegacionController.MENSAJE_MUESTRA_ATRASADA))
                .andExpect(jsonPath("$.nuevaRuta").doesNotExist());
        org.mockito.Mockito.verify(navService, org.mockito.Mockito.never())
                .recalcularManual(anyLong(), anyLong(), anyDouble(), anyDouble(), anyDouble());
    }

    // =========================================================================
    // B4: GET /api/v1/navigations/{id}/recalculos
    // =========================================================================

    @Test
    void historial_sinToken_401() throws Exception {
        mockMvc.perform(get("/api/v1/navigations/1/recalculos"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void historial_dueno_200_conTodosLosCampos() throws Exception {
        OffsetDateTime t = OffsetDateTime.of(2026, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        when(navService.historialRecalculos(7L, 1L)).thenReturn(List.of(
                new RecalculoHistorialDto(1L, t, DisparadorRecalculo.BLOCKED, Accion.RECALCULAR_SEGURA,
                        "AI", true, "TIMEOUT", 12.5, 10.0, true, "Hay un evento en tu ruta."),
                new RecalculoHistorialDto(2L, t.plusMinutes(1), DisparadorRecalculo.REROUTE, Accion.MANTENER,
                        "AI", false, null, null, null, true, null)));

        mockMvc.perform(get("/api/v1/navigations/7/recalculos").with(jwt().jwt(j -> j.subject("1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].creadoEn").exists())
                .andExpect(jsonPath("$[0].disparador").value("BLOCKED"))
                .andExpect(jsonPath("$[0].accion").value("RECALCULAR_SEGURA"))
                .andExpect(jsonPath("$[0].configuracion").value("AI"))
                .andExpect(jsonPath("$[0].usoRespaldo").value(true))
                .andExpect(jsonPath("$[0].motivoRespaldo").value("TIMEOUT"))
                .andExpect(jsonPath("$[0].costoAnterior").value(12.5))
                .andExpect(jsonPath("$[0].costoNuevo").value(10.0))
                .andExpect(jsonPath("$[0].exito").value(true))
                .andExpect(jsonPath("$[0].mensaje").value("Hay un evento en tu ruta."))
                .andExpect(jsonPath("$[1].accion").value("MANTENER"));
    }

    @Test
    void historial_otroUsuario_404() throws Exception {
        when(navService.historialRecalculos(7L, 2L))
                .thenThrow(new NavegacionNoEncontradaException("Navegación 7 no encontrada o no accesible"));
        mockMvc.perform(get("/api/v1/navigations/7/recalculos").with(jwt().jwt(j -> j.subject("2"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Navegación no encontrada"));
    }
}
