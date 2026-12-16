package veterinaria.vargasvet.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TotpTest {

    private static final byte[] SECRETO_DEL_RFC = secretoDelRfc();

    private static byte[] secretoDelRfc() {
        byte[] secreto = new byte[20];
        for (int i = 0; i < secreto.length; i++) {
            secreto[i] = (byte) ('0' + (i + 1) % 10);
        }
        return secreto;
    }

    @Test
    void coincideConLosVectoresDelRfc6238() {
        long[][] vectores = {
                {59L, 94287082L},
                {1111111109L, 7081804L},
                {1111111111L, 14050471L},
                {1234567890L, 89005924L},
                {2000000000L, 69279037L},
                {20000000000L, 65353130L}};

        for (long[] vector : vectores) {
            long paso = Totp.pasoDe(Instant.ofEpochSecond(vector[0]));
            assertThat(Totp.codigo(SECRETO_DEL_RFC, paso, 8))
                    .as("código de 8 dígitos en el segundo " + vector[0])
                    .isEqualTo(String.format("%08d", vector[1]));
        }
    }

    @Test
    void elCodigoDeSeisDigitosSonLosUltimosDelDeOcho() {
        long paso = Totp.pasoDe(Instant.ofEpochSecond(59));

        assertThat(Totp.codigo(SECRETO_DEL_RFC, paso)).isEqualTo("287082");
    }

    @Test
    void aceptaElCodigoDelPasoActualYDeLosVecinos() {
        Instant ahora = Instant.ofEpochSecond(1_700_000_010L);
        long paso = Totp.pasoDe(ahora);

        assertThat(Totp.pasoAceptado(SECRETO_DEL_RFC, Totp.codigo(SECRETO_DEL_RFC, paso), ahora, 1)).hasValue(paso);
        assertThat(Totp.pasoAceptado(SECRETO_DEL_RFC, Totp.codigo(SECRETO_DEL_RFC, paso - 1), ahora, 1)).hasValue(paso - 1);
        assertThat(Totp.pasoAceptado(SECRETO_DEL_RFC, Totp.codigo(SECRETO_DEL_RFC, paso + 1), ahora, 1)).hasValue(paso + 1);
    }

    @Test
    void rechazaUnCodigoFueraDeLaVentana() {
        Instant ahora = Instant.ofEpochSecond(1_700_000_010L);
        long paso = Totp.pasoDe(ahora);

        assertThat(Totp.pasoAceptado(SECRETO_DEL_RFC, Totp.codigo(SECRETO_DEL_RFC, paso - 2), ahora, 1)).isEmpty();
        assertThat(Totp.pasoAceptado(SECRETO_DEL_RFC, Totp.codigo(SECRETO_DEL_RFC, paso + 2), ahora, 1)).isEmpty();
    }

    @Test
    void rechazaCodigosMalFormados() {
        Instant ahora = Instant.ofEpochSecond(1_700_000_010L);

        for (String codigo : new String[]{null, "", "12345", "1234567", "abcdef", "12 345"}) {
            assertThat(Totp.pasoAceptado(SECRETO_DEL_RFC, codigo, ahora, 1))
                    .as("código " + codigo).isEqualTo(OptionalLong.empty());
        }
    }

    @Test
    void base32IdaYVuelta() {
        byte[] secreto = Totp.secretoNuevo();

        String texto = Totp.codificarBase32(secreto);

        assertThat(texto).hasSize(32).matches("[A-Z2-7]+");
        assertThat(Totp.decodificarBase32(texto)).isEqualTo(secreto);
    }

    @Test
    void base32ConocidoDelRfc4648() {
        assertThat(Totp.codificarBase32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
        assertThat(new String(Totp.decodificarBase32("mzxw 6ytb oi"), StandardCharsets.US_ASCII)).isEqualTo("foobar");
    }

    @Test
    void base32RechazaCaracteresAjenos() {
        assertThatThrownBy(() -> Totp.decodificarBase32("AB1CD"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void losSecretosNuevosNoSeRepiten() {
        assertThat(Totp.secretoNuevo()).hasSize(20).isNotEqualTo(Totp.secretoNuevo());
    }

    @Test
    void elEnlaceDelQrLlevaLosParametrosEstandar() {
        String uri = Totp.uri("SoftVet", "super admin", SECRETO_DEL_RFC);

        assertThat(uri).startsWith("otpauth://totp/SoftVet:super%20admin?secret=" + Totp.codificarBase32(SECRETO_DEL_RFC))
                .contains("&issuer=SoftVet")
                .contains("&algorithm=SHA1&digits=6&period=30");
    }
}
