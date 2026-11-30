package veterinaria.vargasvet.security;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import veterinaria.vargasvet.config.WebSecurityConfig;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordEncoderConfigurationTest {

    private final WebSecurityConfig configuracion = Mockito.mock(WebSecurityConfig.class, Mockito.CALLS_REAL_METHODS);

    private PasswordEncoder codificador(int costo) {
        return configuracion.passwordEncoder(costo, 1, 10_000, 64);
    }

    @Test
    void elValorOperativoPorDefectoEs12() throws Exception {
        Properties propiedades = new Properties();
        try (InputStream entrada = new FileInputStream("src/main/resources/application.properties")) {
            propiedades.load(entrada);
        }

        assertThat(propiedades.getProperty("security.bcrypt-strength")).isEqualTo("${BCRYPT_STRENGTH:12}");
    }

    @Test
    void conElValorOperativoLasClavesSeGuardanConBCryptDeCosto12() {
        PasswordEncoder codificador = codificador(12);

        String hash = codificador.encode("Frase extensa de prueba 2026");

        assertThat(hash).matches("^\\$2a\\$12\\$[./A-Za-z0-9]{53}$").doesNotContain("Frase extensa");
        assertThat(codificador.matches("Frase extensa de prueba 2026", hash)).isTrue();
        assertThat(codificador.matches("otra frase", hash)).isFalse();
    }

    @Test
    void elFactorDeCostoEsConfigurable() {
        assertThat(codificador(10).encode("x")).startsWith("$2a$10$");
        assertThat(codificador(13).encode("x")).startsWith("$2a$13$");
    }

    @Test
    void unCostoFueraDelRangoSeguroImpideArrancar() {
        assertThatThrownBy(() -> codificador(9)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> codificador(15)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void losLimitesDeConcurrenciaTienenValoresOperativosPorDefecto() throws Exception {
        Properties propiedades = new Properties();
        try (InputStream entrada = new FileInputStream("src/main/resources/application.properties")) {
            propiedades.load(entrada);
        }

        assertThat(propiedades.getProperty("security.bcrypt-max-concurrent")).isEqualTo("${BCRYPT_MAX_CONCURRENT:0}");
        assertThat(propiedades.getProperty("security.bcrypt-max-wait-ms")).isEqualTo("${BCRYPT_MAX_WAIT_MS:10000}");
        assertThat(propiedades.getProperty("security.bcrypt-max-queue")).isEqualTo("${BCRYPT_MAX_QUEUE:64}");
    }

    @Test
    void elCodificadorQueSeExponeLimitaLasVerificacionesSimultaneas() {
        assertThat(codificador(10)).isInstanceOf(CodificadorConLimiteDeConcurrencia.class);
    }

    @Test
    void losLimitesFueraDeRangoImpidenArrancar() {
        assertThatThrownBy(() -> configuracion.passwordEncoder(12, -1, 10_000, 64))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("security.bcrypt-max-concurrent");
        assertThatThrownBy(() -> configuracion.passwordEncoder(12, 65, 10_000, 64))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("security.bcrypt-max-concurrent");
        assertThatThrownBy(() -> configuracion.passwordEncoder(12, 1, 99, 64))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("security.bcrypt-max-wait-ms");
        assertThatThrownBy(() -> configuracion.passwordEncoder(12, 1, 60_001, 64))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("security.bcrypt-max-wait-ms");
        assertThatThrownBy(() -> configuracion.passwordEncoder(12, 1, 10_000, -1))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("security.bcrypt-max-queue");
        assertThatThrownBy(() -> configuracion.passwordEncoder(12, 1, 10_000, 10_001))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("security.bcrypt-max-queue");
    }

    @Test
    void unHashDeMenorCostoSeDetectaParaVolverAGuardarloAlIniciarSesion() {
        PasswordEncoder codificador = codificador(12);
        String antiguo = new BCryptPasswordEncoder(10).encode("Frase extensa de prueba 2026");

        assertThat(codificador.matches("Frase extensa de prueba 2026", antiguo)).isTrue();
        assertThat(codificador.upgradeEncoding(antiguo)).isTrue();
        assertThat(codificador.upgradeEncoding(codificador.encode("Frase extensa de prueba 2026"))).isFalse();
    }
}
