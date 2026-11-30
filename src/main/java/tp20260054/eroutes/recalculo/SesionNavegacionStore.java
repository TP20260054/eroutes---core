package tp20260054.eroutes.recalculo;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Almacén en memoria de sesiones de navegación activas.
 *
 * <p>Las sesiones expiran por inactividad ({@code eroutes.recalculo.sesion-ttl-min}, 120 por
 * defecto). Se expulsan de dos formas: al acceder a una sesión expirada (se elimina y se
 * responde como inexistente) y con una tarea periódica cada 60 s. La comprobación de
 * expiración y la eliminación son atómicas por clave ({@link ConcurrentHashMap#computeIfPresent}),
 * igual que el "toque" de actividad en {@link #obtener}, así que una muestra de posición
 * concurrente nunca pierde su sesión a medio camino por la purga.
 *
 * <p>Cada usuario puede tener como máximo {@code eroutes.recalculo.max-sesiones-por-usuario}
 * sesiones (3 por defecto); al guardar una nueva que supere el límite se expulsan las más
 * antiguas de ese usuario y se devuelven sus ids para que el servicio las cierre en BD.
 *
 * <p>El acceso a una sesión ajena (usuarioId distinto) devuelve {@code Optional.empty()}, y la
 * capa de servicio lanza {@link NavegacionNoEncontradaException} → 404.
 */
@Component
public class SesionNavegacionStore {

    private static final Logger log = LoggerFactory.getLogger(SesionNavegacionStore.class);

    static final long TTL_MIN_DEFECTO = 120;
    static final int MAX_POR_USUARIO_DEFECTO = 3;

    private final ConcurrentHashMap<Long, SesionNavegacion> sesiones = new ConcurrentHashMap<>();
    /** Serializa las altas para que el límite por usuario no se supere con altas concurrentes. */
    private final Object lockAltas = new Object();

    private final Duration ttl;
    private final int maxPorUsuario;
    private final Clock clock;

    /** Valores por defecto (120 min, 3 sesiones por usuario), reloj del sistema. */
    public SesionNavegacionStore() {
        this(TTL_MIN_DEFECTO, MAX_POR_USUARIO_DEFECTO, Clock.systemUTC());
    }

    @Autowired
    public SesionNavegacionStore(
            @Value("${eroutes.recalculo.sesion-ttl-min:120}") long sesionTtlMin,
            @Value("${eroutes.recalculo.max-sesiones-por-usuario:3}") int maxPorUsuario) {
        this(sesionTtlMin, maxPorUsuario, Clock.systemUTC());
    }

    SesionNavegacionStore(long sesionTtlMin, int maxPorUsuario, Clock clock) {
        if (sesionTtlMin <= 0) throw new IllegalArgumentException("sesion-ttl-min debe ser > 0");
        if (maxPorUsuario <= 0) throw new IllegalArgumentException("max-sesiones-por-usuario debe ser > 0");
        this.ttl = Duration.ofMinutes(sesionTtlMin);
        this.maxPorUsuario = maxPorUsuario;
        this.clock = clock;
    }

    // -------------------------------------------------------------------------

    /**
     * Guarda la sesión. Si el usuario ya tiene {@code maxPorUsuario} sesiones vigentes, expulsa
     * las más antiguas (por creación) hasta dejar sitio para la nueva.
     *
     * @return ids de navegación expulsadas por el límite (vacío si ninguna)
     */
    public List<Long> guardar(SesionNavegacion sesion) {
        Instant ahora = clock.instant();
        Instant limite = ahora.minus(ttl);
        List<Long> expulsadas = new ArrayList<>();
        synchronized (lockAltas) {
            sesion.tocarAcceso(ahora);
            List<SesionNavegacion> delUsuario = new ArrayList<>();
            for (SesionNavegacion s : sesiones.values()) {
                if (s.usuarioId() != sesion.usuarioId() || s.navegacionId() == sesion.navegacionId()) continue;
                if (eliminarSiExpirada(s.navegacionId(), limite)) continue; // las expiradas no cuentan
                delUsuario.add(s);
            }
            delUsuario.sort(Comparator.comparing(SesionNavegacion::creadaEn)
                    .thenComparingLong(SesionNavegacion::navegacionId));
            int sobrantes = delUsuario.size() + 1 - maxPorUsuario;
            for (int i = 0; i < sobrantes; i++) {
                SesionNavegacion vieja = delUsuario.get(i);
                if (sesiones.remove(vieja.navegacionId(), vieja)) expulsadas.add(vieja.navegacionId());
            }
            sesiones.put(sesion.navegacionId(), sesion);
        }
        if (!expulsadas.isEmpty()) {
            log.info("[Sesiones] Límite de {} por usuario: cerradas {} sesión(es) antigua(s)",
                    maxPorUsuario, expulsadas.size());
        }
        return expulsadas;
    }

    /**
     * Busca la sesión verificando que pertenece al usuario dado.
     * Devuelve {@code Optional.empty()} si no existe, si expiró (y la elimina) o si es de otro
     * usuario. Actualiza el último acceso cuando la encuentra.
     */
    public Optional<SesionNavegacion> obtener(long navegacionId, long usuarioId) {
        Instant ahora = clock.instant();
        Instant limite = ahora.minus(ttl);
        SesionNavegacion sesion = sesiones.computeIfPresent(navegacionId, (id, s) -> {
            if (s.inactivaDesde(limite)) return null;            // expulsión al acceder
            if (s.usuarioId() == usuarioId) s.tocarAcceso(ahora);
            return s;
        });
        if (sesion == null || sesion.usuarioId() != usuarioId) return Optional.empty();
        return Optional.of(sesion);
    }

    public void eliminar(long navegacionId) {
        sesiones.remove(navegacionId);
    }

    /** Número de sesiones en memoria (incluye expiradas aún no purgadas). */
    int cantidad() {
        return sesiones.size();
    }

    // -------------------------------------------------------------------------

    /** Elimina sesiones sin actividad durante más del TTL. */
    @Scheduled(fixedDelay = 60_000)
    public void purgarExpiradas() {
        Instant limite = clock.instant().minus(ttl);
        AtomicInteger eliminadas = new AtomicInteger();
        for (Long id : sesiones.keySet()) {
            if (eliminarSiExpirada(id, limite)) eliminadas.incrementAndGet();
        }
        if (eliminadas.get() > 0) {
            log.info("[Sesiones] Purgadas {} sesión(es) expirada(s)", eliminadas.get());
        }
    }

    /** Elimina la sesión si está inactiva desde {@code limite}; atómico respecto de {@link #obtener}. */
    private boolean eliminarSiExpirada(long navegacionId, Instant limite) {
        boolean[] eliminada = {false};
        sesiones.computeIfPresent(navegacionId, (id, s) -> {
            if (s.inactivaDesde(limite)) { eliminada[0] = true; return null; }
            return s;
        });
        return eliminada[0];
    }
}
