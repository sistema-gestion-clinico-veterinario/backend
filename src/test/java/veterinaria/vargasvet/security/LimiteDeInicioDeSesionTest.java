package veterinaria.vargasvet.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class LimiteDeInicioDeSesionTest {

    @Test
    void elLimiteSeguroDejaSiempreUnaConexionLibreParaLaSegundaConexionDeCadaInicio() {
        for (int pool = 3; pool <= 200; pool++) {
            int limite = LimitadorDeInicioDeSesion.limiteSeguro(pool);
            assertThat(2 * limite).as("pool %d", pool).isLessThan(pool);
        }
        assertThat(LimitadorDeInicioDeSesion.limiteSeguro(10)).isEqualTo(4);
        assertThat(LimitadorDeInicioDeSesion.limiteSeguro(1)).isEqualTo(1);
    }

    @Test
    void unValorConfiguradoMayorQueElSeguroSeReducePeroUnoMenorSeRespeta() {
        assertThat(new LimitadorDeInicioDeSesion(10, 50, 100).maximoSimultaneos()).isEqualTo(4);
        assertThat(new LimitadorDeInicioDeSesion(10, 2, 100).maximoSimultaneos()).isEqualTo(2);
        assertThat(new LimitadorDeInicioDeSesion(10, 0, 100).maximoSimultaneos()).isEqualTo(4);
    }

    @Test
    void nuncaHayMasInicioDeSesionEnCursoQueElLimiteAunqueLleguenMuchosALaVez() throws Exception {
        LimitadorDeInicioDeSesion limitador = new LimitadorDeInicioDeSesion(10, 0, 5_000);
        AtomicInteger enCurso = new AtomicInteger();
        AtomicInteger maximoVisto = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(40);
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<Boolean>> resultados = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            resultados.add(pool.submit(() -> {
                salida.await();
                if (!limitador.adquirir()) {
                    return false;
                }
                try {
                    int ahora = enCurso.incrementAndGet();
                    maximoVisto.accumulateAndGet(ahora, Math::max);
                    Thread.sleep(20);
                    enCurso.decrementAndGet();
                    return true;
                } finally {
                    limitador.liberar();
                }
            }));
        }
        salida.countDown();
        for (Future<Boolean> r : resultados) {
            assertThat(r.get(20, TimeUnit.SECONDS)).isTrue();
        }
        pool.shutdownNow();
        assertThat(maximoVisto.get()).isLessThanOrEqualTo(4).isGreaterThan(1);
        assertThat(limitador.enCurso()).isZero();
    }

    @Test
    void siNoHayLugarDentroDeLaEsperaMaximaSeRechaza() throws Exception {
        LimitadorDeInicioDeSesion limitador = new LimitadorDeInicioDeSesion(3, 0, 50);
        assertThat(limitador.adquirir()).isTrue();
        assertThat(limitador.adquirir()).isFalse();
        limitador.liberar();
        assertThat(limitador.adquirir()).isTrue();
    }

    private MockHttpServletRequest peticion(String metodo, String ruta) {
        return new MockHttpServletRequest(metodo, ruta);
    }

    @Test
    void soloLasRutasDeInicioDeSesionPasanPorElLimite() {
        LimiteDeInicioDeSesionFilter filtro = new LimiteDeInicioDeSesionFilter(10, 0, 100);
        assertThat(filtro.aplica(peticion("POST", "/api/v1/auth/login"))).isTrue();
        assertThat(filtro.aplica(peticion("POST", "/api/v1/auth/admin-login"))).isTrue();
        assertThat(filtro.aplica(peticion("POST", "/api/v1/auth/admin-login/segundo-factor/iniciar"))).isTrue();
        assertThat(filtro.aplica(peticion("POST", "/api/v1/auth/admin-login/segundo-factor/confirmar"))).isTrue();
        assertThat(filtro.aplica(peticion("POST", "/api/v1/auth/google/reactivate"))).isTrue();
        assertThat(filtro.aplica(peticion("GET", "/api/v1/auth/google/callback"))).isTrue();
        assertThat(filtro.aplica(peticion("GET", "/api/v1/auth/login"))).isFalse();
        assertThat(filtro.aplica(peticion("POST", "/api/v1/auth/refresh"))).isFalse();
        assertThat(filtro.aplica(peticion("POST", "/api/v1/citas"))).isFalse();
    }

    @Test
    void unaPeticionFueraDeLasRutasNoSeRetieneNiConsumeLugar() throws Exception {
        LimiteDeInicioDeSesionFilter filtro = new LimiteDeInicioDeSesionFilter(3, 0, 50);
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        AtomicInteger pasaron = new AtomicInteger();
        FilterChain cadena = (req, res) -> pasaron.incrementAndGet();
        for (int i = 0; i < 5; i++) {
            filtro.doFilter(peticion("POST", "/api/v1/citas"), respuesta, cadena);
        }
        assertThat(pasaron.get()).isEqualTo(5);
    }

    @Test
    void siLaCadenaFallaElLugarSeLibera() throws Exception {
        LimiteDeInicioDeSesionFilter filtro = new LimiteDeInicioDeSesionFilter(3, 0, 50);
        FilterChain falla = (req, res) -> {
            throw new IllegalStateException("fallo del controlador");
        };
        for (int i = 0; i < 3; i++) {
            try {
                filtro.doFilter(peticion("POST", "/api/v1/auth/login"), new MockHttpServletResponse(), falla);
            } catch (IllegalStateException esperado) {
                assertThat(esperado).hasMessage("fallo del controlador");
            }
        }
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        AtomicInteger pasaron = new AtomicInteger();
        filtro.doFilter(peticion("POST", "/api/v1/auth/login"), respuesta, (req, res) -> pasaron.incrementAndGet());
        assertThat(pasaron.get()).isEqualTo(1);
        assertThat(respuesta.getStatus()).isEqualTo(200);
    }

    @Test
    void saturadoResponde503ConReintentoYSinEjecutarElInicioDeSesion() throws Exception {
        LimiteDeInicioDeSesionFilter filtro = new LimiteDeInicioDeSesionFilter(3, 0, 50);
        CountDownLatch dentro = new CountDownLatch(1);
        CountDownLatch soltar = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<?> ocupante = pool.submit(() -> {
            filtro.doFilter(peticion("POST", "/api/v1/auth/login"), new MockHttpServletResponse(), (req, res) -> {
                dentro.countDown();
                try {
                    soltar.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            return null;
        });
        assertThat(dentro.await(5, TimeUnit.SECONDS)).isTrue();

        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        AtomicInteger ejecuto = new AtomicInteger();
        filtro.doFilter(peticion("POST", "/api/v1/auth/login"), respuesta, (req, res) -> ejecuto.incrementAndGet());

        assertThat(respuesta.getStatus()).isEqualTo(503);
        assertThat(respuesta.getHeader("Retry-After")).isEqualTo("5");
        assertThat(respuesta.getContentAsString()).contains("\"success\":false");
        assertThat(ejecuto.get()).isZero();

        soltar.countDown();
        ocupante.get(5, TimeUnit.SECONDS);
        pool.shutdownNow();
    }
}
