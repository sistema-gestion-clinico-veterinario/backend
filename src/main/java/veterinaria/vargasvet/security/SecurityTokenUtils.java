package veterinaria.vargasvet.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

public final class SecurityTokenUtils {
    private static final SecureRandom RANDOM = new SecureRandom();

    private SecurityTokenUtils() {}

    public static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Liga el enlace de activación a una clínica sin revelar ningún dato de otra.
     * El valor completo se guarda únicamente como hash en la base de datos. */
    public static String generateForCompany(Integer companyId) {
        return companyId == null ? generate() : companyId + "." + generate();
    }

    public static Optional<Integer> companyIdFrom(String token) {
        if (token == null) return Optional.empty();
        int separator = token.indexOf('.');
        if (separator <= 0) return Optional.empty();
        try {
            int companyId = Integer.parseInt(token.substring(0, separator));
            return companyId > 0 ? Optional.of(companyId) : Optional.empty();
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    public static String hash(String token) {
        if (token == null || token.isBlank()) return "";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no está disponible", ex);
        }
    }
}
