package veterinaria.vargasvet.domain.enums;

public enum FuenteDatoPersonal {
    INGRESADO_POR_PERSONAL("Ingresado por el personal de la clínica a nombre del titular"),
    INGRESADO_POR_EL_TITULAR("Ingresado por el propio titular");

    private final String descripcion;

    FuenteDatoPersonal(String descripcion) {
        this.descripcion = descripcion;
    }

    public String getDescripcion() {
        return descripcion;
    }
}
