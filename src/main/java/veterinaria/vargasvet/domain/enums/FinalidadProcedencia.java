package veterinaria.vargasvet.domain.enums;

public enum FinalidadProcedencia {
    ATENCION_VETERINARIA("Gestión de la atención veterinaria y de la relación con el cliente");

    private final String descripcion;

    FinalidadProcedencia(String descripcion) {
        this.descripcion = descripcion;
    }

    public String getDescripcion() {
        return descripcion;
    }
}
