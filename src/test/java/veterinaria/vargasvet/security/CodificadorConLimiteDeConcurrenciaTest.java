package veterinaria.vargasvet.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import veterinaria.vargasvet.exception.ServicioSaturadoException;

import java.time.Duration;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodificadorConLimiteDeConcurrenciaTest {

    private static final long LIMITE_DE_PRUEBA_SEGUNDOS = 10;

    private final ExecutorService hilos = Executors.newCachedThreadPool();

    @AfterEach
    void cerrar() {
        hilos.shutdownNow();
    }

    @Test
    void nuncaSuperaLaConcurrenciaMaximaAunqueLleguenMuchasSolicitudesAlMismoTiempo() throws Exception {
        Medidor delegado = new Medidor(40);
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 2, Duration.ofSeconds(10), 100);

        List<Future<Boolean>> resultados = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            resultados.add(hilos.submit(() -> limitado.matches("clave", "clave")));
        }

        for (Future<Boolean> resultado : resultados) {
            assertThat(resultado.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(delegado.maximoSimultaneas()).isBetween(1, 2);
    }

    @Test
    void rechazaCuandoLaEsperaMaximaSeAgotaYSeRecuperaAlLiberarse() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofMillis(200), 10);
        Future<Boolean> primero = hilos.submit(() -> limitado.matches("a", "a"));
        delegado.esperarQueEntreAlguien();

        assertThatThrownBy(() -> limitado.matches("b", "b")).isInstanceOf(ServicioSaturadoException.class);

        delegado.liberar();
        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        assertThat(limitado.matches("c", "c")).isTrue();
    }

    @Test
    void rechazaDeInmediatoSiLaColaEstaLlena() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofSeconds(30), 1);
        Future<Boolean> primero = hilos.submit(() -> limitado.matches("a", "a"));
        delegado.esperarQueEntreAlguien();
        Future<Boolean> segundo = hilos.submit(() -> limitado.matches("b", "b"));
        esperarEnCola(limitado, 1);

        long inicio = System.nanoTime();
        assertThatThrownBy(() -> limitado.matches("c", "c")).isInstanceOf(ServicioSaturadoException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(2));

        delegado.liberar();
        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        assertThat(segundo.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void sinColaDeEsperaAtiendeSiHayPermisoYRechazaSiNo() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofSeconds(30), 0);
        delegado.liberar();
        assertThat(limitado.matches("a", "a")).isTrue();

        Bloqueable ocupado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia sinHolgura =
                new CodificadorConLimiteDeConcurrencia(ocupado, 1, Duration.ofSeconds(30), 0);
        Future<Boolean> primero = hilos.submit(() -> sinHolgura.matches("a", "a"));
        ocupado.esperarQueEntreAlguien();
        assertThatThrownBy(() -> sinHolgura.matches("b", "b")).isInstanceOf(ServicioSaturadoException.class);
        ocupado.liberar();
        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void liberaElPermisoAunqueElCodificadorFalle() {
        PasswordEncoder defectuoso = new PasswordEncoder() {
            @Override
            public String encode(CharSequence rawPassword) {
                throw new IllegalStateException("falla");
            }

            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                throw new IllegalStateException("falla");
            }
        };
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(defectuoso, 1, Duration.ofMillis(200), 4);

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> limitado.matches("a", "a")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> limitado.encode("a")).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void unHiloInterrumpidoEnLaEsperaSeRechazaYConservaLaInterrupcion() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofSeconds(30), 4);
        Future<Boolean> primero = hilos.submit(() -> limitado.matches("a", "a"));
        delegado.esperarQueEntreAlguien();
        AtomicReference<Throwable> error = new AtomicReference<>();
        AtomicBoolean interrumpido = new AtomicBoolean();
        Thread espera = new Thread(() -> {
            try {
                limitado.matches("b", "b");
            } catch (Throwable e) {
                error.set(e);
            }
            interrumpido.set(Thread.currentThread().isInterrupted());
        });
        espera.start();
        esperarEnCola(limitado, 1);

        espera.interrupt();
        espera.join(TimeUnit.SECONDS.toMillis(LIMITE_DE_PRUEBA_SEGUNDOS));

        assertThat(error.get()).isInstanceOf(ServicioSaturadoException.class);
        assertThat(interrumpido.get()).isTrue();
        assertThat(limitado.enEspera()).isZero();
        delegado.liberar();
        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void atiendeEnOrdenDeLlegada() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofSeconds(30), 10);
        Future<Boolean> primero = hilos.submit(() -> limitado.matches("p", "p"));
        delegado.esperarQueEntreAlguien();
        List<Future<Boolean>> esperando = new ArrayList<>();
        String[] llegadas = {"a", "b", "c"};
        for (int i = 0; i < llegadas.length; i++) {
            String clave = llegadas[i];
            esperando.add(hilos.submit(() -> limitado.matches(clave, clave)));
            esperarEnCola(limitado, i + 1);
        }

        delegado.liberar();

        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        for (Future<Boolean> f : esperando) {
            assertThat(f.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(delegado.ordenDeEntrada()).containsExactly("p", "a", "b", "c");
    }

    @Test
    void laCodificacionComparteElMismoLimiteQueLaVerificacion() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofMillis(200), 4);
        Future<Boolean> primero = hilos.submit(() -> limitado.matches("a", "a"));
        delegado.esperarQueEntreAlguien();

        assertThatThrownBy(() -> limitado.encode("b")).isInstanceOf(ServicioSaturadoException.class);

        delegado.liberar();
        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void laConsultaDeSiHayQueRecodificarNoOcupaPermisoNiEspera() throws Exception {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofSeconds(30), 4);
        Future<Boolean> primero = hilos.submit(() -> limitado.matches("a", "a"));
        delegado.esperarQueEntreAlguien();

        assertThat(limitado.upgradeEncoding("hash")).isTrue();

        delegado.liberar();
        assertThat(primero.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void losParametrosInvalidosSeRechazanAlConstruir() {
        PasswordEncoder base = new Medidor(0);

        assertThatThrownBy(() -> new CodificadorConLimiteDeConcurrencia(null, 1, Duration.ofSeconds(1), 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CodificadorConLimiteDeConcurrencia(base, 0, Duration.ofSeconds(1), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CodificadorConLimiteDeConcurrencia(base, 1, Duration.ZERO, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CodificadorConLimiteDeConcurrencia(base, 1, null, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CodificadorConLimiteDeConcurrencia(base, 1, Duration.ofSeconds(1), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elTiempoDeReintentoQueSeInformaEstaEnUnRangoConVariacion() {
        Bloqueable delegado = new Bloqueable();
        CodificadorConLimiteDeConcurrencia limitado =
                new CodificadorConLimiteDeConcurrencia(delegado, 1, Duration.ofMillis(100), 0);
        hilos.submit(() -> limitado.matches("a", "a"));
        delegado.esperarQueEntreAlguien();

        List<Integer> reintentos = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            try {
                limitado.matches("b", "b");
            } catch (ServicioSaturadoException e) {
                reintentos.add(e.getReintentarEnSegundos());
            }
        }
        delegado.liberar();

        assertThat(reintentos).hasSize(40).allMatch(s -> s >= 3 && s <= 7);
        assertThat(reintentos.stream().distinct().count()).isGreaterThan(1);
    }

    private static void esperarEnCola(CodificadorConLimiteDeConcurrencia limitado, int esperados)
            throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIMITE_DE_PRUEBA_SEGUNDOS);
        while (limitado.enEspera() != esperados) {
            if (System.nanoTime() > limite) {
                throw new AssertionError("No llegaron " + esperados + " solicitudes a la cola");
            }
            Thread.sleep(5);
        }
    }

    private static final class Medidor implements PasswordEncoder {
        private final long duracionMs;
        private final AtomicInteger activas = new AtomicInteger();
        private final AtomicInteger maximo = new AtomicInteger();

        Medidor(long duracionMs) {
            this.duracionMs = duracionMs;
        }

        int maximoSimultaneas() {
            return maximo.get();
        }

        @Override
        public String encode(CharSequence rawPassword) {
            return rawPassword.toString();
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            int actuales = activas.incrementAndGet();
            maximo.accumulateAndGet(actuales, Math::max);
            try {
                Thread.sleep(duracionMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                activas.decrementAndGet();
            }
            return rawPassword.toString().equals(encodedPassword);
        }
    }

    private static final class Bloqueable implements PasswordEncoder {
        private final CountDownLatch alguienEntro = new CountDownLatch(1);
        private final CountDownLatch liberacion = new CountDownLatch(1);
        private final List<String> orden = Collections.synchronizedList(new ArrayList<>());

        void esperarQueEntreAlguien() {
            try {
                if (!alguienEntro.await(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)) {
                    throw new AssertionError("Nadie llegó al codificador");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }

        void liberar() {
            liberacion.countDown();
        }

        List<String> ordenDeEntrada() {
            synchronized (orden) {
                return new ArrayList<>(orden);
            }
        }

        @Override
        public String encode(CharSequence rawPassword) {
            return rawPassword.toString();
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            orden.add(rawPassword.toString());
            alguienEntro.countDown();
            try {
                if (!liberacion.await(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)) {
                    throw new AssertionError("El codificador no fue liberado");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return rawPassword.toString().equals(encodedPassword);
        }

        @Override
        public boolean upgradeEncoding(String encodedPassword) {
            return true;
        }
    }
}
