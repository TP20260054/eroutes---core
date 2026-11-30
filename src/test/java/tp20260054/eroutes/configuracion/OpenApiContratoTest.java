package tp20260054.eroutes.configuracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tp20260054.eroutes.busqueda.BusquedaProperties;
import tp20260054.eroutes.busqueda.BusquedaService;
import tp20260054.eroutes.busqueda.PlacesController;
import tp20260054.eroutes.eventos.EventoVialController;
import tp20260054.eroutes.eventos.EventoVialService;
import tp20260054.eroutes.mapeado.controller.MapaController;
import tp20260054.eroutes.mapeado.service.TramoService;
import tp20260054.eroutes.recalculo.NavegacionController;
import tp20260054.eroutes.recalculo.NavegacionService;
import tp20260054.eroutes.recalculo.ProgresoService;
import tp20260054.eroutes.recalculo.RecalculoProperties;
import tp20260054.eroutes.recalculo.RecalculoService;
import tp20260054.eroutes.routing.controller.RuteoController;
import tp20260054.eroutes.routing.graph.GrafoProvider;
import tp20260054.eroutes.routing.service.RuteoService;
import tp20260054.eroutes.usuarios.AuthController;
import tp20260054.eroutes.usuarios.AuthService;
import tp20260054.eroutes.usuarios.MeController;
import tp20260054.eroutes.usuarios.UsuarioService;
import tp20260054.eroutes.usuarios.VehiculosController;

/**
 * Contrato OpenAPI generado por springdoc con todos los controladores reales (servicios
 * simulados, sin base de datos).
 *
 * <p>Siempre verifica el contrato generado y el archivo {@code docs/openapi.json}. Para
 * regenerar el archivo: {@code ./mvnw test -Dtest=OpenApiContratoTest -Dopenapi.generar=true}.
 */
@SpringBootTest(classes = {PerfilProdTestApp.class,
        NavegacionController.class, EventoVialController.class, RuteoController.class,
        MapaController.class, PlacesController.class, AuthController.class,
        MeController.class, VehiculosController.class})
@AutoConfigureMockMvc
class OpenApiContratoTest {

    private static final Path ARCHIVO = Path.of("docs", "openapi.json");

    @Autowired MockMvc mockMvc;

    @MockitoBean GrafoProvider grafoProvider;
    @MockitoBean NavegacionService navegacionService;
    @MockitoBean RecalculoService recalculoService;
    @MockitoBean RecalculoProperties recalculoProperties;
    @MockitoBean ProgresoService progresoService;
    @MockitoBean EventoVialService eventoVialService;
    @MockitoBean RuteoService ruteoService;
    @MockitoBean TramoService tramoService;
    @MockitoBean BusquedaService busquedaService;
    @MockitoBean BusquedaProperties busquedaProperties;
    @MockitoBean AuthService authService;
    @MockitoBean UsuarioService usuarioService;

    private final ObjectMapper json = new ObjectMapper();

    private String generar() throws Exception {
        return mockMvc.perform(get("/v3/api-docs").with(r -> { r.setServerPort(8080); return r; }))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void contratoGenerado_contieneNavegacionEventosYCamposNuevos() throws Exception {
        String generado = generar();
        verificarContrato(json.readTree(generado));
        if (Boolean.getBoolean("openapi.generar")) {
            Files.writeString(ARCHIVO, generado, StandardCharsets.UTF_8);
        }
    }

    @Test
    void archivoDocsOpenapi_estaActualizado() throws Exception {
        assertThat(ARCHIVO).exists();
        verificarContrato(json.readTree(Files.readString(ARCHIVO, StandardCharsets.UTF_8)));
    }

    private static void verificarContrato(JsonNode api) {
        JsonNode paths = api.path("paths");
        List<String> operaciones = new ArrayList<>();
        paths.properties().forEach(p -> p.getValue().fieldNames()
                .forEachRemaining(m -> operaciones.add(m.toUpperCase() + " " + p.getKey())));

        assertThat(operaciones).contains(
                "POST /api/v1/navigations",
                "POST /api/v1/navigations/{id}/position",
                "POST /api/v1/navigations/{id}/recalculations",
                "POST /api/v1/navigations/{id}/finish",
                "GET /api/v1/navigations/{id}/recalculos",
                "POST /api/v1/events",
                "POST /api/v1/events/{id}/resolve");

        JsonNode schemas = api.path("components").path("schemas");
        assertThat(schemas.path("RutaDto").path("properties").path("instrucciones")
                .path("items").path("$ref").asText()).isEqualTo("#/components/schemas/InstruccionDto");
        assertThat(schemas.path("InstruccionDto").path("properties").has("siguienteTipo")).isTrue();
        assertThat(schemas.path("RespuestaPosicionDto").path("properties").path("progreso")
                .path("$ref").asText()).isEqualTo("#/components/schemas/ProgresoDto");

        JsonNode historial = paths.path("/api/v1/navigations/{id}/recalculos").path("get")
                .path("responses").path("200").path("content").path("*/*").path("schema");
        assertThat(historial.path("type").asText()).isEqualTo("array");
        assertThat(historial.path("items").path("$ref").asText())
                .isEqualTo("#/components/schemas/RecalculoHistorialDto");
        JsonNode item = schemas.path("RecalculoHistorialDto").path("properties");
        List<String> campos = new ArrayList<>();
        item.fieldNames().forEachRemaining(campos::add);
        assertThat(campos).contains("id", "creadoEn", "disparador", "accion",
                "configuracion", "usoRespaldo", "motivoRespaldo", "costoAnterior", "costoNuevo",
                "exito", "mensaje");
        List<String> acciones = new ArrayList<>();
        item.path("accion").path("enum").forEach(a -> acciones.add(a.asText()));
        assertThat(acciones).containsExactly("MANTENER", "RECALCULAR_VIGENTE", "RECALCULAR_SEGURA");
    }
}
