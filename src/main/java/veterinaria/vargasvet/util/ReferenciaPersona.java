package veterinaria.vargasvet.util;

import veterinaria.vargasvet.domain.entity.Usuario;

public final class ReferenciaPersona {

    private ReferenciaPersona() {
    }

    public static String conId(Usuario usuario) {
        return usuario == null || usuario.getId() == null ? "sin identificar" : "con ID " + usuario.getId();
    }

    public static String de(Usuario usuario) {
        return usuario == null || usuario.getId() == null
                ? "una persona" : "la persona con ID " + usuario.getId();
    }
}
