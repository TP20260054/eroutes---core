package tp20260054.eroutes.recalculo;

import java.time.Instant;
import java.util.List;

import tp20260054.eroutes.navegacion.ConfiguracionNavegacion;
import tp20260054.eroutes.recalculo.dto.ProgresoDto;
import tp20260054.eroutes.routing.costo.Preset;
import tp20260054.eroutes.routing.dto.RutaDto;
import tp20260054.eroutes.routing.graph.Arista;
import tp20260054.eroutes.vehiculo.PerfilVehiculo;

/**
 * Estado en memoria de una sesión de navegación activa.
 *
 * <p>Una sesión es propiedad de un único usuario: solo el dueño (JWT
 * {@code subject} = {@code usuarioId}) puede acceder a ella. El
 * {@link SesionNavegacionStore} devuelve {@code empty} cuando el
 * {@code usuarioId} no coincide, y la capa de servicio lanza 404.
 *
 * <p>No es thread-safe por sí sola; toda la sincronización se gestiona
 * mediante {@code synchronized} sobre la propia sesión en
 * {@link SesionNavegacionStore}, que es suficiente para las operaciones
 * secuenciales de una sesión individual.
 */
public final class SesionNavegacion {

    // ---- Identidad ----
    private final long navegacionId;
    private final long usuarioId;
    private final PerfilVehiculo perfil;
    private final ConfiguracionNavegacion configuracion;

    // ---- Preset vigente ----
    // Acción 2 (RECALCULAR_SEGURA) NO cambia el preset vigente (D10)
    private final Preset preset;

    // ---- Ruta activa ----
    private List<Arista> aristasRuta;
    /** RutaDto de la ruta vigente: se actualiza al iniciar y en cada recálculo exitoso. */
    private volatile RutaDto rutaDto;

    // ---- Detector de desvío ----
    private volatile DetectorDesvio.EstadoDesvio estadoDesvio;

    // ---- Tiempo de vida ----
    private final Instant creadaEn;
    private volatile Instant ultimoAcceso;

    // ---- Orden de muestras (B3) ----
    // Timestamp (epoch ms) de la última muestra aceptada; Long.MIN_VALUE si aún no hay.
    private long ultimoTimestampMs = Long.MIN_VALUE;
    // Progreso de la última muestra válida (sin coordenadas) y su timestamp.
    private ProgresoDto ultimoProgreso;
    private long ultimoProgresoTimestampMs = Long.MIN_VALUE;

    // ---- Antirrebote (D12) ----
    // Conjunto de disparadores de la última decisión (representado como bitmask
    // con los bits de los enum Disparador). Solo se consulta a la política cuando
    // el conjunto cambia o ha pasado el cooldown.
    private volatile int ultimosDisparadores;   // bitmask
    private volatile Instant ultimaDecision;    // null si nunca se tomó una

    // -------------------------------------------------------------------------

    public SesionNavegacion(long navegacionId, long usuarioId,
                            PerfilVehiculo perfil,
                            ConfiguracionNavegacion configuracion,
                            Preset preset,
                            List<Arista> aristasRuta) {
        this.navegacionId    = navegacionId;
        this.usuarioId       = usuarioId;
        this.perfil          = perfil;
        this.configuracion   = configuracion;
        this.preset          = preset;
        this.aristasRuta     = List.copyOf(aristasRuta);
        this.estadoDesvio    = new DetectorDesvio.EstadoDesvio(this.aristasRuta);
        this.creadaEn        = Instant.now();
        this.ultimoAcceso    = this.creadaEn;
        this.ultimosDisparadores = 0;
        this.ultimaDecision  = null;
    }

    // ---- Getters ----

    public long navegacionId()                 { return navegacionId; }
    public long usuarioId()                    { return usuarioId; }
    public PerfilVehiculo perfil()             { return perfil; }
    public ConfiguracionNavegacion configuracion() { return configuracion; }
    public Preset preset()                     { return preset; }
    public List<Arista> aristasRuta()          { return aristasRuta; }
    public RutaDto rutaDto()                   { return rutaDto; }
    public DetectorDesvio.EstadoDesvio estadoDesvio() { return estadoDesvio; }
    public Instant ultimoAcceso()              { return ultimoAcceso; }
    public Instant creadaEn()                  { return creadaEn; }
    public int ultimosDisparadores()           { return ultimosDisparadores; }
    public Instant ultimaDecision()            { return ultimaDecision; }

    // ---- Mutaciones ----

    /** Reemplaza la ruta activa (tras un recálculo exitoso) y reinicia el estado de desvío. */
    public synchronized void reemplazarRuta(List<Arista> nuevasAristas) {
        this.aristasRuta = List.copyOf(nuevasAristas);
        this.estadoDesvio = new DetectorDesvio.EstadoDesvio(this.aristasRuta);
        tocarAcceso();
    }

    /** Reemplaza la ruta activa incluyendo el DTO completo (instrucciones, coordenadas). */
    public synchronized void reemplazarRuta(List<Arista> nuevasAristas, RutaDto nuevaRutaDto) {
        this.aristasRuta = List.copyOf(nuevasAristas);
        this.estadoDesvio = new DetectorDesvio.EstadoDesvio(this.aristasRuta);
        this.rutaDto = nuevaRutaDto;
        tocarAcceso();
    }

    public synchronized void setRutaDto(RutaDto dto) {
        this.rutaDto = dto;
    }

    public synchronized void tocarAcceso() {
        tocarAcceso(Instant.now());
    }

    /** Marca actividad en el instante dado (el almacén usa su propio reloj). */
    public void tocarAcceso(Instant instante) {
        this.ultimoAcceso = instante; // volatile: no requiere el monitor de la sesión
    }

    /** true si no hubo actividad desde {@code limite} (exclusivo). */
    public boolean inactivaDesde(Instant limite) {
        return ultimoAcceso.isBefore(limite);
    }

    /**
     * Acepta una muestra si su timestamp no es anterior al de la última aceptada, y lo
     * registra. Atómico respecto de otras muestras de la misma sesión.
     *
     * @return false si la muestra es anterior a la última aceptada (se debe ignorar)
     */
    public synchronized boolean aceptarMuestra(long timestampMs) {
        if (timestampMs < ultimoTimestampMs) return false;
        ultimoTimestampMs = timestampMs;
        return true;
    }

    /** Guarda el progreso calculado para la muestra con ese timestamp, si es la más reciente. */
    public synchronized void registrarProgreso(long timestampMs, ProgresoDto progreso) {
        if (progreso == null || timestampMs < ultimoProgresoTimestampMs) return;
        ultimoProgreso = progreso;
        ultimoProgresoTimestampMs = timestampMs;
    }

    /** Progreso de la última muestra válida; null si aún no hay. */
    public synchronized ProgresoDto ultimoProgreso() {
        return ultimoProgreso;
    }

    public synchronized void registrarDecision(int disparadoresBitmask) {
        this.ultimosDisparadores = disparadoresBitmask;
        this.ultimaDecision = Instant.now();
    }

    // -------------------------------------------------------------------------
}
