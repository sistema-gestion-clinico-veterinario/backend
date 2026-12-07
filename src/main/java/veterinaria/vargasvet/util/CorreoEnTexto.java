package veterinaria.vargasvet.util;

import java.util.regex.Pattern;

public final class CorreoEnTexto {

    public static final String MARCADOR = "[correo]";

    private static final Pattern CORREO = Pattern.compile(
            "[A-Za-z0-9._%+-]+@(?!anonimizado\\.invalid)[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private CorreoEnTexto() {
    }

    public static String retirar(String texto) {
        if (texto == null || texto.indexOf('@') < 0) {
            return texto;
        }
        return CORREO.matcher(texto).replaceAll(MARCADOR);
    }
}
