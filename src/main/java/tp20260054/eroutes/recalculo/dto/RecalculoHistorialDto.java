package tp20260054.eroutes.recalculo.dto;

import java.time.OffsetDateTime;
import tp20260054.eroutes.navegacion.DisparadorRecalculo;
import tp20260054.eroutes.navegacion.Recalculo;
import tp20260054.eroutes.recalculo.Accion;

/**
 * Elemento de {@code GET /api/v1/navigations/{id}/recalculos}: una decisión de recálculo
 * registrada. {@code accion} se expone con el nombre del enum (no el código numérico).
 */
public record RecalculoHistorialDto(
        Long id,
        OffsetDateTime creadoEn,
        DisparadorRecalculo disparador,
        Accion accion,
        String configuracion,
        boolean usoRespaldo,
        String motivoRespaldo,   // null si no se usó respaldo
        Double costoAnterior,    // null si la ruta anterior estaba bloqueada o no había valor comparable
        Double costoNuevo,       // null si no hubo ruta nueva
        boolean exito,
        String mensaje) {

    public static RecalculoHistorialDto de(Recalculo r) {
        return new RecalculoHistorialDto(
                r.getId(),
                r.getCreadoEn(),
                r.getDisparador(),
                r.getAccion() != null ? Accion.deCodigo(r.getAccion()) : null,
                r.getConfiguracion(),
                r.isUsoRespaldo(),
                r.getMotivoRespaldo(),
                r.getCostoAnterior(),
                r.getCostoNuevo(),
                r.isExito(),
                r.getMensaje());
    }
}
