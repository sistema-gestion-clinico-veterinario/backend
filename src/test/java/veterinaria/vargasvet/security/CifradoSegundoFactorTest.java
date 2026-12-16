package veterinaria.vargasvet.security;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CifradoSegundoFactorTest {

    private static byte[] clave(int relleno) {
        byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) relleno);
        return bytes;
    }

    @Test
    void cifraYDescifraConElMismoContexto() {
        CifradoSegundoFactor cifrado = new CifradoSegundoFactor(clave(1));

        String guardado = cifrado.cifrar("JBSWY3DPEHPK3PXP", "segundo-factor:7");

        assertThat(guardado).doesNotContain("JBSWY3DPEHPK3PXP");
        assertThat(cifrado.descifrar(guardado, "segundo-factor:7")).isEqualTo("JBSWY3DPEHPK3PXP");
    }

    @Test
    void elMismoTextoNoDaElMismoCifrado() {
        CifradoSegundoFactor cifrado = new CifradoSegundoFactor(clave(1));

        assertThat(cifrado.cifrar("secreto", "ctx")).isNotEqualTo(cifrado.cifrar("secreto", "ctx"));
    }

    @Test
    void unSecretoCopiadoAOtraCuentaNoSeDescifra() {
        CifradoSegundoFactor cifrado = new CifradoSegundoFactor(clave(1));
        String guardado = cifrado.cifrar("secreto", "segundo-factor:7");

        assertThatThrownBy(() -> cifrado.descifrar(guardado, "segundo-factor:8"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void otraClaveNoDescifra() {
        String guardado = new CifradoSegundoFactor(clave(1)).cifrar("secreto", "ctx");

        assertThatThrownBy(() -> new CifradoSegundoFactor(clave(2)).descifrar(guardado, "ctx"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void laHuellaEsEstableYDependeDeLaClave() {
        CifradoSegundoFactor uno = new CifradoSegundoFactor(clave(1));

        assertThat(uno.huella("ABCDE12345")).hasSize(64).isEqualTo(uno.huella("ABCDE12345"));
        assertThat(uno.huella("ABCDE12345")).isNotEqualTo(uno.huella("ABCDE12346"));
        assertThat(uno.huella("ABCDE12345")).isNotEqualTo(new CifradoSegundoFactor(clave(2)).huella("ABCDE12345"));
    }

    @Test
    void exigeUnaClaveDe32Bytes() {
        assertThatThrownBy(() -> new CifradoSegundoFactor(new byte[16]))
                .isInstanceOf(IllegalStateException.class);
    }
}
