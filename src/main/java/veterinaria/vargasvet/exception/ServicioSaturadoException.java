package veterinaria.vargasvet.exception;

public class ServicioSaturadoException extends RuntimeException {

    public static final String MENSAJE =
            "El servicio está atendiendo muchas solicitudes. Intenta de nuevo en unos segundos.";

    private final int reintentarEnSegundos;

    public ServicioSaturadoException(int reintentarEnSegundos) {
        super(MENSAJE, null, false, false);
        if (reintentarEnSegundos < 1) {
            throw new IllegalArgumentException("El tiempo de reintento debe ser positivo");
        }
        this.reintentarEnSegundos = reintentarEnSegundos;
    }

    public int getReintentarEnSegundos() {
        return reintentarEnSegundos;
    }
}
