package veterinaria.vargasvet.dto.request;

import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.util.regex.Pattern;

public record ReferenciaPago(String operacion, String ultimosDigitos) {

    public static final ReferenciaPago NINGUNA = new ReferenciaPago(null, null);

    private static final Pattern OPERACION = Pattern.compile("[A-Za-z0-9-]{4,30}");
    private static final Pattern DIGITOS = Pattern.compile("\\d{4}");

    public static boolean esDigital(MetodoPago metodo) {
        return metodo == MetodoPago.YAPE || metodo == MetodoPago.PLIN || metodo == MetodoPago.TARJETA;
    }

    public static ReferenciaPago de(MetodoPago metodo, String operacion, String ultimosDigitos) {
        if (!esDigital(metodo)) return NINGUNA;
        return new ReferenciaPago(limpiar(operacion), metodo == MetodoPago.TARJETA ? limpiar(ultimosDigitos) : null);
    }

    public static boolean operacionPresente(MetodoPago metodo, String operacion) {
        return !esDigital(metodo) || limpiar(operacion) != null;
    }

    public static boolean operacionConFormato(String operacion) {
        String limpia = limpiar(operacion);
        return limpia == null || OPERACION.matcher(limpia).matches();
    }

    public static boolean ultimosDigitosValidos(MetodoPago metodo, String ultimosDigitos) {
        if (metodo != MetodoPago.TARJETA) return true;
        String limpios = limpiar(ultimosDigitos);
        return limpios != null && DIGITOS.matcher(limpios).matches();
    }

    private static String limpiar(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }
}
