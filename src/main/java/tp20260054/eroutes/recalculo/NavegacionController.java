package tp20260054.eroutes.recalculo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tp20260054.eroutes.eventos.EventoVial;
import tp20260054.eroutes.eventos.dto.EventoVialDto;
import tp20260054.eroutes.mapeado.dto.Coordenada;
import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.recalculo.dto.IniciarNavegacionDto;
import tp20260054.eroutes.recalculo.dto.MuestraPosicionDto;
import tp20260054.eroutes.recalculo.dto.NavegacionIniciadaDto;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.recalculo.dto.RecalculoDetalleDto;
import tp20260054.eroutes.recalculo.dto.RecalculoHistorialDto;
import tp20260054.eroutes.recalculo.dto.RecalculoManualDto;
import tp20260054.eroutes.recalculo.dto.RespuestaPosicionDto;
import tp20260054.eroutes.routing.dto.RutaDto;

@RestController
@RequestMapping("/api/v1/navigations")
@RequiredArgsConstructor
@Tag(name = "Navegación", description = "Sesiones de navegación y recálculo adaptativo")
@SecurityRequirement(name = "bearerAuth")
public class NavegacionController {

    private final NavegacionService navService;
    private final RecalculoService recalculoService;
    private final RecalculoProperties props;
    private final ProgresoService progresoService;

    /** Tolerancia para timestamps del cliente adelantados respecto del servidor. */
    static final long MAX_ADELANTO_TIMESTAMP_MS = 5 * 60 * 1000L;

    static final String MENSAJE_MUESTRA_ATRASADA =
            "Se ignoró la muestra: su timestamp es anterior al de la última muestra recibida";

    // =========================================================================
    // POST /api/v1/navigations
    // =========================================================================

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Iniciar una sesión de navegación")
    public NavegacionIniciadaDto iniciar(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody IniciarNavegacionDto dto) {

        Long usuarioId = Long.parseLong(jwt.getSubject());

        // La configuración solo se acepta si el flag de desarrollo está activo
        ConfiguracionNavegacion config = dto.configuracion();
        if (config != null && !props.permitirConfiguracionEnSolicitud()) {
            throw new MuestraInvalidaException(
                    "El parámetro 'configuracion' no está habilitado en este entorno");
        }

        return navService.iniciar(
                usuarioId,
                dto.origen().lat(), dto.origen().lng(),
                dto.destino().lat(), dto.destino().lng(),
                dto.preset(),
                dto.vehiculoId(),
                config);
    }

    // =========================================================================
    // POST /api/v1/navigations/{id}/position
    // =========================================================================

    @PostMapping("/{id}/position")
    @Operation(summary = "Enviar una muestra de posición")
    public RespuestaPosicionDto posicion(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id,
            @RequestBody MuestraPosicionDto dto) { // validación explícita en validarMuestra (mensajes en español)

        Long usuarioId = Long.parseLong(jwt.getSubject());
        long timestampMs = validarMuestra(dto);

        // Muestra fuera de orden: 200 sin recalcular, con el progreso de la última válida
        if (navService.esMuestraAtrasada(id, usuarioId, timestampMs)) {
            ProgresoDto ultimo = navService.obtenerSesion(id, usuarioId)
                    .map(SesionNavegacion::ultimoProgreso).orElse(null);
            return new RespuestaPosicionDto(List.of(), null, ultimo);
        }

        RecalculoService.ResultadoPosicion resultado = recalculoService.procesarPosicion(
                id, usuarioId, dto.lat(), dto.lng(), dto.velocidadKmh());

        List<EventoVialDto> aledanos = resultado.eventosAledanos().stream()
                .map(this::toEventoDto).toList();

        RecalculoDetalleDto detalle = resultado.huboDisparador()
                ? new RecalculoDetalleDto(
                        resultado.disparador(),
                        resultado.accion(),
                        resultado.usoRespaldo(),
                        resultado.mensaje(),
                        resultado.nuevaRuta(),
                        resultado.exito(),
                        resultado.tiempoCalculoMs())
                : null;

        // Ruta vigente post-recálculo (si hubo) o la de inicio de navegación
        var sesionOpt = navService.obtenerSesion(id, usuarioId);
        ProgresoDto progreso = sesionOpt.map(sesion -> {
            RutaDto rutaVigente = resultado.nuevaRuta() != null
                    ? resultado.nuevaRuta()
                    : sesion.rutaDto();
            if (rutaVigente == null) return null;
            return progresoService.calcular(
                    sesion,
                    resultado.desvioInstante(),
                    resultado.distanciaARutaM(),
                    rutaVigente.instrucciones(),
                    rutaVigente.tiempoEstimadoS(),
                    rutaVigente.distanciaM(),
                    rutaVigente.coordenadas(),
                    dto.lat(),
                    dto.lng()).orElse(null);
        }).orElse(null);
        if (progreso != null) {
            ProgresoDto p = progreso;
            sesionOpt.ifPresent(sesion -> sesion.registrarProgreso(timestampMs, p));
        }

        return new RespuestaPosicionDto(aledanos, detalle, progreso);
    }

    @PostMapping("/{id}/finish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Finalizar una sesión de navegación")
    public void finish(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id) {
        Long usuarioId = Long.parseLong(jwt.getSubject());
        navService.finalizar(id, usuarioId);
    }

    // =========================================================================
    // POST /api/v1/navigations/{id}/recalculations  — recálculo manual
    // =========================================================================

    @PostMapping("/{id}/recalculations")
    @Operation(summary = "Forzar un recálculo manual")
    public RecalculoManualDto recalculoManual(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id,
            @RequestBody MuestraPosicionDto dto) { // validación explícita en validarMuestra (mensajes en español)

        Long usuarioId = Long.parseLong(jwt.getSubject());
        long timestampMs = validarMuestra(dto);
        if (navService.esMuestraAtrasada(id, usuarioId, timestampMs)) {
            return new RecalculoManualDto(false, MENSAJE_MUESTRA_ATRASADA, null);
        }
        return navService.recalcularManual(id, usuarioId, dto.lat(), dto.lng(), dto.velocidadKmh());
    }

    // =========================================================================
    // GET /api/v1/navigations/{id}/recalculos  — historial de decisiones
    // =========================================================================

    @GetMapping("/{id}/recalculos")
    @Operation(summary = "Historial de decisiones de recálculo de la navegación (solo el dueño)")
    public List<RecalculoHistorialDto> historialRecalculos(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id) {
        Long usuarioId = Long.parseLong(jwt.getSubject());
        return navService.historialRecalculos(id, usuarioId);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /**
     * Valida la muestra (además de las anotaciones del DTO) y resuelve su timestamp.
     *
     * @return timestamp de la muestra en epoch ms; la hora del servidor si no vino
     * @throws MuestraInvalidaException si falta un campo, no es finito, está fuera de rango o
     *         el timestamp está más de 5 minutos en el futuro (→ 400)
     */
    private long validarMuestra(MuestraPosicionDto dto) {
        if (dto.lat() == null || dto.lng() == null || dto.velocidadKmh() == null) {
            throw new MuestraInvalidaException(
                    "lat, lng y velocidadKmh son obligatorios");
        }
        validarRango("lat", dto.lat(), -90.0, 90.0);
        validarRango("lng", dto.lng(), -180.0, 180.0);
        validarRango("velocidadKmh", dto.velocidadKmh(), 0.0, 200.0);
        long ahoraMs = System.currentTimeMillis();
        if (dto.timestamp() == null) return ahoraMs;
        if (dto.timestamp() > ahoraMs + MAX_ADELANTO_TIMESTAMP_MS) {
            throw new MuestraInvalidaException(
                    "El timestamp de la muestra está más de 5 minutos en el futuro");
        }
        return dto.timestamp();
    }

    private static void validarRango(String campo, double valor, double min, double max) {
        if (!Double.isFinite(valor)) {
            throw new MuestraInvalidaException(campo + " debe ser un número finito");
        }
        if (valor < min || valor > max) {
            throw new MuestraInvalidaException(
                    campo + " debe estar entre " + fmt(min) + " y " + fmt(max));
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private EventoVialDto toEventoDto(EventoVial ev) {
        return new EventoVialDto(
                ev.getId(), ev.getTipo(), ev.getGravedad(), ev.getTramoId(),
                new Coordenada(ev.getGeom().getY(), ev.getGeom().getX()),
                ev.getEstado(), ev.getMotivo(),
                ev.getCreadoEn(), ev.getExpiraEn());
    }
}
