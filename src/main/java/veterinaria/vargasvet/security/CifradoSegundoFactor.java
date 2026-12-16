package veterinaria.vargasvet.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Component
public class CifradoSegundoFactor {

    private static final int BYTES_NONCE = 12;
    private static final int BITS_ETIQUETA = 128;
    private static final String DOMINIO_DE_DERIVACION = "segundo-factor-plataforma-v1";
    private static final String DOMINIO_DE_HUELLA = "segundo-factor-plataforma-huella-v1";

    private final SecretKeySpec claveDeCifrado;
    private final SecretKeySpec claveDeHuella;
    private final SecureRandom azar = new SecureRandom();

    @Autowired
    public CifradoSegundoFactor(@Value("${app.segundo-factor.key:}") String claveConfigurada,
                                @Value("${jwt.private-key:classpath:keys/private_key.pem}") String ubicacionLlaveJwt,
                                ResourceLoader cargador) {
        this(claveConfigurada == null || claveConfigurada.isBlank()
                ? derivar(contenidoDeLaLlave(ubicacionLlaveJwt, cargador))
                : decodificar(claveConfigurada));
    }

    CifradoSegundoFactor(byte[] clave) {
        if (clave == null || clave.length != 32) {
            throw new IllegalStateException("La clave del segundo factor debe tener 32 bytes");
        }
        this.claveDeCifrado = new SecretKeySpec(clave, "AES");
        this.claveDeHuella = new SecretKeySpec(resumir(DOMINIO_DE_HUELLA, clave), "HmacSHA256");
    }

    public String cifrar(String texto, String contexto) {
        try {
            byte[] nonce = new byte[BYTES_NONCE];
            azar.nextBytes(nonce);
            Cipher cifrador = Cipher.getInstance("AES/GCM/NoPadding");
            cifrador.init(Cipher.ENCRYPT_MODE, claveDeCifrado, new GCMParameterSpec(BITS_ETIQUETA, nonce));
            cifrador.updateAAD(contexto.getBytes(StandardCharsets.UTF_8));
            byte[] cifrado = cifrador.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            byte[] unido = new byte[nonce.length + cifrado.length];
            System.arraycopy(nonce, 0, unido, 0, nonce.length);
            System.arraycopy(cifrado, 0, unido, nonce.length, cifrado.length);
            return Base64.getEncoder().encodeToString(unido);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("No se pudo cifrar el secreto del segundo factor", ex);
        }
    }

    public String descifrar(String contenido, String contexto) {
        try {
            byte[] unido = Base64.getDecoder().decode(contenido);
            if (unido.length <= BYTES_NONCE) {
                throw new IllegalArgumentException("Contenido cifrado demasiado corto");
            }
            Cipher cifrador = Cipher.getInstance("AES/GCM/NoPadding");
            cifrador.init(Cipher.DECRYPT_MODE, claveDeCifrado, new GCMParameterSpec(BITS_ETIQUETA, unido, 0, BYTES_NONCE));
            cifrador.updateAAD(contexto.getBytes(StandardCharsets.UTF_8));
            return new String(cifrador.doFinal(unido, BYTES_NONCE, unido.length - BYTES_NONCE), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException("El secreto del segundo factor no se pudo descifrar", ex);
        }
    }

    public String huella(String texto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(claveDeHuella);
            return HexFormat.of().formatHex(mac.doFinal(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 no está disponible", ex);
        }
    }

    private static byte[] decodificar(String base64) {
        try {
            return Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("app.segundo-factor.key debe estar en Base64 (openssl rand -base64 32)", ex);
        }
    }

    private static String contenidoDeLaLlave(String valor, ResourceLoader cargador) {
        String normalizado = valor.replace("\\n", "\n").trim();
        if (normalizado.startsWith("-----BEGIN")) {
            return normalizado;
        }
        Resource recurso = cargador.getResource(valor);
        try (InputStream entrada = recurso.getInputStream()) {
            return new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo leer la llave JWT para derivar la clave del segundo factor");
        }
    }

    private static byte[] derivar(String contenidoPem) {
        return resumir(DOMINIO_DE_DERIVACION, contenidoPem.replaceAll("\\s+", "").getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] resumir(String dominio, byte[] material) {
        try {
            MessageDigest resumen = MessageDigest.getInstance("SHA-256");
            resumen.update(dominio.getBytes(StandardCharsets.UTF_8));
            resumen.update(material);
            return resumen.digest();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 no está disponible", ex);
        }
    }
}
