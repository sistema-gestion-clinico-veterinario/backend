package veterinaria.vargasvet.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.OptionalLong;

public final class Totp {

    public static final int DIGITOS = 6;
    public static final int PERIODO_SEGUNDOS = 30;

    private static final int BYTES_DEL_SECRETO = 20;
    private static final String ALFABETO_BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom AZAR = new SecureRandom();

    private Totp() {
    }

    public static byte[] secretoNuevo() {
        byte[] secreto = new byte[BYTES_DEL_SECRETO];
        AZAR.nextBytes(secreto);
        return secreto;
    }

    public static long pasoDe(Instant instante) {
        return Math.floorDiv(instante.getEpochSecond(), PERIODO_SEGUNDOS);
    }

    public static String codigo(byte[] secreto, long paso) {
        return codigo(secreto, paso, DIGITOS);
    }

    static String codigo(byte[] secreto, long paso, int digitos) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secreto, "HmacSHA1"));
            byte[] resumen = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(paso).array());
            int inicio = resumen[resumen.length - 1] & 0x0f;
            int binario = ((resumen[inicio] & 0x7f) << 24)
                    | ((resumen[inicio + 1] & 0xff) << 16)
                    | ((resumen[inicio + 2] & 0xff) << 8)
                    | (resumen[inicio + 3] & 0xff);
            int modulo = 1;
            for (int i = 0; i < digitos; i++) {
                modulo *= 10;
            }
            return String.format("%0" + digitos + "d", binario % modulo);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA1 no está disponible", ex);
        }
    }

    public static OptionalLong pasoAceptado(byte[] secreto, String codigo, Instant ahora, int ventana) {
        if (codigo == null || codigo.length() != DIGITOS) {
            return OptionalLong.empty();
        }
        byte[] recibido = codigo.getBytes(StandardCharsets.UTF_8);
        long actual = pasoDe(ahora);
        OptionalLong aceptado = OptionalLong.empty();
        for (long paso = actual - ventana; paso <= actual + ventana; paso++) {
            byte[] esperado = codigo(secreto, paso).getBytes(StandardCharsets.UTF_8);
            if (MessageDigest.isEqual(esperado, recibido)) {
                aceptado = OptionalLong.of(paso);
            }
        }
        return aceptado;
    }

    public static String uri(String emisor, String cuenta, byte[] secreto) {
        return "otpauth://totp/" + codificarUri(emisor) + ":" + codificarUri(cuenta)
                + "?secret=" + codificarBase32(secreto)
                + "&issuer=" + codificarUri(emisor)
                + "&algorithm=SHA1&digits=" + DIGITOS + "&period=" + PERIODO_SEGUNDOS;
    }

    public static String codificarBase32(byte[] datos) {
        StringBuilder salida = new StringBuilder((datos.length * 8 + 4) / 5);
        int acumulado = 0;
        int bits = 0;
        for (byte dato : datos) {
            acumulado = (acumulado << 8) | (dato & 0xff);
            bits += 8;
            while (bits >= 5) {
                salida.append(ALFABETO_BASE32.charAt((acumulado >> (bits - 5)) & 31));
                bits -= 5;
            }
            acumulado &= (1 << bits) - 1;
        }
        if (bits > 0) {
            salida.append(ALFABETO_BASE32.charAt((acumulado << (5 - bits)) & 31));
        }
        return salida.toString();
    }

    public static byte[] decodificarBase32(String texto) {
        String limpio = texto.replace("=", "").replace(" ", "").toUpperCase(Locale.ROOT);
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        int acumulado = 0;
        int bits = 0;
        for (char caracter : limpio.toCharArray()) {
            int valor = ALFABETO_BASE32.indexOf(caracter);
            if (valor < 0) {
                throw new IllegalArgumentException("El texto no está en Base32");
            }
            acumulado = (acumulado << 5) | valor;
            bits += 5;
            if (bits >= 8) {
                salida.write((acumulado >> (bits - 8)) & 0xff);
                bits -= 8;
                acumulado &= (1 << bits) - 1;
            }
        }
        return salida.toByteArray();
    }

    private static String codificarUri(String valor) {
        return URLEncoder.encode(valor, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
