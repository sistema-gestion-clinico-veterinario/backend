package veterinaria.vargasvet.security;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class LimitadorDeInicioDeSesion {

    private final int maximoSimultaneos;
    private final long esperaMaximaMs;
    private final Semaphore permisos;

    public LimitadorDeInicioDeSesion(int tamanoDelPool, int configurado, long esperaMaximaMs) {
        int seguro = limiteSeguro(tamanoDelPool);
        this.maximoSimultaneos = configurado > 0 ? Math.min(configurado, seguro) : seguro;
        this.esperaMaximaMs = esperaMaximaMs;
        this.permisos = new Semaphore(maximoSimultaneos, true);
    }

    public static int limiteSeguro(int tamanoDelPool) {
        return Math.max(1, (tamanoDelPool - 1) / 2);
    }

    public boolean adquirir() throws InterruptedException {
        return permisos.tryAcquire(esperaMaximaMs, TimeUnit.MILLISECONDS);
    }

    public void liberar() {
        permisos.release();
    }

    public int maximoSimultaneos() {
        return maximoSimultaneos;
    }

    public int enCurso() {
        return maximoSimultaneos - permisos.availablePermits();
    }
}
