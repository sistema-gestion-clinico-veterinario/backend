package veterinaria.vargasvet;

import java.security.SecureRandom;

public final class ClaveDePrueba {

    private static final SecureRandom AZAR = new SecureRandom();
    private static final String MAYUSCULAS = "BCDFGHJKLMNPQRSTVWXZ";
    private static final String MINUSCULAS = "bcdfghjkmnpqrstvwxz";
    private static final String DIGITOS = "2346789";
    private static final String SIMBOLOS = "!#$%&*+?";

    private ClaveDePrueba() {
    }

    public static String nueva() {
        String clave;
        do {
            clave = tomar(MAYUSCULAS, 5) + tomar(MINUSCULAS, 5) + tomar(DIGITOS, 3) + tomar(SIMBOLOS, 2);
        } while (tieneSecuencia(clave));
        return clave;
    }

    private static String tomar(String alfabeto, int cantidad) {
        StringBuilder resultado = new StringBuilder();
        while (resultado.length() < cantidad) {
            char candidato = alfabeto.charAt(AZAR.nextInt(alfabeto.length()));
            if (resultado.indexOf(String.valueOf(candidato)) < 0) {
                resultado.append(candidato);
            }
        }
        return resultado.toString();
    }

    private static boolean tieneSecuencia(String clave) {
        for (int i = 0; i + 2 < clave.length(); i++) {
            int a = clave.charAt(i + 1) - clave.charAt(i);
            int b = clave.charAt(i + 2) - clave.charAt(i + 1);
            if (Math.abs(a) == 1 && a == b) {
                return true;
            }
        }
        return false;
    }
}
