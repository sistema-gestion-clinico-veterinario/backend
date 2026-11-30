package veterinaria.vargasvet.ers.seguridad;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import veterinaria.vargasvet.dto.request.LoginDTO;
import veterinaria.vargasvet.exception.ServicioSaturadoException;
import veterinaria.vargasvet.security.AccountLockoutService;
import veterinaria.vargasvet.security.CodificadorConLimiteDeConcurrencia;
import veterinaria.vargasvet.service.UsuarioService;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import({ConfiguracionDePruebaSeguridad.class, LoginSaturadoIntegrationTest.Configuracion.class})
@TestPropertySource(locations = {"file:src/main/resources/application.properties", "classpath:aislamiento.properties"},
        properties = "spring.datasource.url=jdbc:h2:mem:vargasvet_login_saturado;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class LoginSaturadoIntegrationTest {

    private static final long LIMITE_DE_PRUEBA_SEGUNDOS = 15;

    @Autowired private UsuarioService usuarioService;
    @Autowired private DosEmpresasSembradas sembrador;
    @Autowired private PasswordEncoder codificador;
    @Autowired private AccountLockoutService bloqueo;

    private final ExecutorService hilos = Executors.newCachedThreadPool();
    private DosEmpresasSembradas.Empresa empresa;
    private String hashDeOtraCuenta;

    @BeforeAll
    void sembrar() {
        empresa = sembrador.sembrar("SAT");
        hashDeOtraCuenta = codificador.encode("otra clave");
        assertThatThrownBy(() -> usuarioService.login(credenciales("no.existe", "x")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @AfterAll
    void cerrar() {
        hilos.shutdownNow();
    }

    @Test
    void saturadoRechazaIgualALaCuentaQueExisteQueALaQueNoYNoLaCuentaComoIntentoFallido() throws Exception {
        CountDownLatch dentro = new CountDownLatch(1);
        CountDownLatch libera = new CountDownLatch(1);
        Configuracion.RETENCION.retener(dentro, libera);
        Future<Boolean> ocupante = hilos.submit(() -> codificador.matches("x", hashDeOtraCuenta));
        assertThat(dentro.await(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        clearInvocations(bloqueo);

        AtomicReference<Throwable> existenteCorrecta = new AtomicReference<>();
        AtomicReference<Throwable> existenteIncorrecta = new AtomicReference<>();
        AtomicReference<Throwable> inexistente = new AtomicReference<>();
        try {
            capturar(existenteCorrecta, () -> usuarioService.login(credenciales("admin.sat", DosEmpresasSembradas.CLAVE)));
            capturar(existenteIncorrecta, () -> usuarioService.login(credenciales("cliente1.sat", "incorrecta")));
            capturar(inexistente, () -> usuarioService.login(credenciales("no.existe", "incorrecta")));
        } finally {
            libera.countDown();
        }
        assertThat(ocupante.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isFalse();

        assertThat(existenteCorrecta.get()).isInstanceOf(ServicioSaturadoException.class);
        assertThat(existenteIncorrecta.get()).isInstanceOf(ServicioSaturadoException.class);
        assertThat(inexistente.get()).isInstanceOf(ServicioSaturadoException.class);
        assertThat(existenteCorrecta.get().getMessage())
                .isEqualTo(existenteIncorrecta.get().getMessage())
                .isEqualTo(inexistente.get().getMessage());
        verify(bloqueo, never()).registerFailedAttempt(any());
        verify(bloqueo, never()).registerSuccessfulLogin(any());
    }

    @Test
    void trasLiberarseElLimiteLaMismaCuentaPuedeIniciarSesion() throws Exception {
        CountDownLatch dentro = new CountDownLatch(1);
        CountDownLatch libera = new CountDownLatch(1);
        Configuracion.RETENCION.retener(dentro, libera);
        Future<Boolean> ocupante = hilos.submit(() -> codificador.matches("x", hashDeOtraCuenta));
        assertThat(dentro.await(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> usuarioService.login(credenciales("admin.sat", DosEmpresasSembradas.CLAVE)))
                .isInstanceOf(ServicioSaturadoException.class);
        libera.countDown();
        ocupante.get(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS);

        assertThat(usuarioService.login(credenciales("admin.sat", DosEmpresasSembradas.CLAVE)).getToken()).isNotBlank();
    }

    private void capturar(AtomicReference<Throwable> destino, Runnable accion) {
        try {
            accion.run();
        } catch (Throwable e) {
            destino.set(e);
        }
    }

    private LoginDTO credenciales(String usuario, String clave) {
        LoginDTO dto = new LoginDTO();
        dto.setSlug(empresa.slug());
        dto.setUsername(usuario);
        dto.setPassword(clave);
        return dto;
    }

    @TestConfiguration
    static class Configuracion {

        static final Retencion RETENCION = new Retencion();

        @Bean
        @Primary
        PasswordEncoder codificadorSaturable() {
            return new CodificadorConLimiteDeConcurrencia(RETENCION, 1, Duration.ofMillis(100), 0);
        }

        static final class Retencion implements PasswordEncoder {
            private final PasswordEncoder real = new BCryptPasswordEncoder(10);
            private volatile CountDownLatch dentro;
            private volatile CountDownLatch libera;

            void retener(CountDownLatch dentro, CountDownLatch libera) {
                this.libera = libera;
                this.dentro = dentro;
            }

            @Override
            public String encode(CharSequence rawPassword) {
                return real.encode(rawPassword);
            }

            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                CountDownLatch espera = libera;
                CountDownLatch aviso = dentro;
                if (espera != null && aviso != null && "x".contentEquals(rawPassword)) {
                    aviso.countDown();
                    try {
                        espera.await(LIMITE_DE_PRUEBA_SEGUNDOS, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return real.matches(rawPassword, encodedPassword);
            }

            @Override
            public boolean upgradeEncoding(String encodedPassword) {
                return real.upgradeEncoding(encodedPassword);
            }
        }
    }
}
