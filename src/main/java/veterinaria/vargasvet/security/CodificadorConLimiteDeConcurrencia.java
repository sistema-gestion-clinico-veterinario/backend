package veterinaria.vargasvet.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import veterinaria.vargasvet.exception.ServicioSaturadoException;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public final class CodificadorConLimiteDeConcurrencia implements PasswordEncoder {

    private static final Logger log = LoggerFactory.getLogger(CodificadorConLimiteDeConcurrencia.class);
    private static final long INTERVALO_ENTRE_AVISOS_NANOS = TimeUnit.SECONDS.toNanos(10);
    private static final int REINTENTO_MINIMO_SEGUNDOS = 3;
    private static final int VARIACION_DEL_REINTENTO_SEGUNDOS = 5;

    private final PasswordEncoder delegado;
    private final int concurrenciaMaxima;
    private final Semaphore permisos;
    private final long esperaMaximaNanos;
    private final int maximoEnEspera;
    private final AtomicInteger enEspera = new AtomicInteger();
    private final AtomicLong rechazosSinAvisar = new AtomicLong();
    private final AtomicLong ultimoAvisoNanos = new AtomicLong(System.nanoTime() - INTERVALO_ENTRE_AVISOS_NANOS);

    public CodificadorConLimiteDeConcurrencia(PasswordEncoder delegado, int concurrenciaMaxima,
            Duration esperaMaxima, int maximoEnEspera) {
        this.delegado = Objects.requireNonNull(delegado, "El codificador es obligatorio");
        if (concurrenciaMaxima < 1) {
            throw new IllegalArgumentException("La concurrencia máxima debe ser al menos 1");
        }
        if (esperaMaxima == null || esperaMaxima.isZero() || esperaMaxima.isNegative()) {
            throw new IllegalArgumentException("La espera máxima debe ser positiva");
        }
        if (maximoEnEspera < 0) {
            throw new IllegalArgumentException("El máximo en espera no puede ser negativo");
        }
        this.concurrenciaMaxima = concurrenciaMaxima;
        this.permisos = new Semaphore(concurrenciaMaxima, true);
        this.esperaMaximaNanos = esperaMaxima.toNanos();
        this.maximoEnEspera = maximoEnEspera;
    }

    @Override
    public String encode(CharSequence rawPassword) {
        return conPermiso(() -> delegado.encode(rawPassword));
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        return conPermiso(() -> delegado.matches(rawPassword, encodedPassword));
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        return delegado.upgradeEncoding(encodedPassword);
    }

    int enEspera() {
        return enEspera.get();
    }

    private <T> T conPermiso(Supplier<T> operacion) {
        adquirir();
        try {
            return operacion.get();
        } finally {
            permisos.release();
        }
    }

    private void adquirir() {
        try {
            if (permisos.tryAcquire(0, TimeUnit.NANOSECONDS)) {
                return;
            }
            int esperando = enEspera.incrementAndGet();
            try {
                if (esperando > maximoEnEspera || !permisos.tryAcquire(esperaMaximaNanos, TimeUnit.NANOSECONDS)) {
                    throw rechazo();
                }
            } finally {
                enEspera.decrementAndGet();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw rechazo();
        }
    }

    private ServicioSaturadoException rechazo() {
        rechazosSinAvisar.incrementAndGet();
        long ahora = System.nanoTime();
        long ultimo = ultimoAvisoNanos.get();
        if (ahora - ultimo >= INTERVALO_ENTRE_AVISOS_NANOS && ultimoAvisoNanos.compareAndSet(ultimo, ahora)) {
            log.warn("Verificaciones de contraseña rechazadas por saturación: {} desde el último aviso "
                            + "(concurrencia máxima {}, en espera {}, máximo en espera {})",
                    rechazosSinAvisar.getAndSet(0), concurrenciaMaxima, enEspera.get(), maximoEnEspera);
        }
        return new ServicioSaturadoException(REINTENTO_MINIMO_SEGUNDOS
                + ThreadLocalRandom.current().nextInt(VARIACION_DEL_REINTENTO_SEGUNDOS));
    }
}
