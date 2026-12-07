package veterinaria.vargasvet.domain.enums;

public enum TipoDescarga {

    HORARIO_PDF("Horarios", "DESCARGAR_PDF_HORARIO", "descargó el PDF del cuadrante de horarios"),
    HORARIO_EXCEL("Horarios", "DESCARGAR_EXCEL_HORARIO", "descargó el Excel del cuadrante de horarios"),
    CARTILLA_VACUNACION("Cartilla", "DESCARGAR_CARTILLA_VACUNACION", "descargó la cartilla de vacunación"),
    CARTILLA_DESPARASITACION("Cartilla", "DESCARGAR_CARTILLA_DESPARASITACION", "descargó la cartilla de desparasitación"),
    RECETA_PDF("Recetas", "IMPRIMIR_RECETA", "imprimió/descargó una receta médica"),
    HISTORIA_CLINICA_PDF("Historias Clínicas", "DESCARGAR_HISTORIA_CLINICA_PDF", "descargó la historia clínica completa en PDF"),
    NOTA_VENTA_PDF("Facturación", "DESCARGAR_NOTA_VENTA_PDF", "descargó la nota de venta de un pago"),
    REPORTE_CLINICO_PDF("Reportes", "DESCARGAR_REPORTE_PDF", "descargó el reporte clínico en PDF"),
    REPORTE_CLINICO_EXCEL("Reportes", "DESCARGAR_REPORTE_EXCEL", "descargó el reporte clínico en Excel"),
    REPORTE_VENTAS_PRODUCTOS_PDF("Reportes", "DESCARGAR_REPORTE_VENTAS_PDF", "descargó el reporte de ventas y productos en PDF"),
    REPORTE_VENTAS_PRODUCTOS_EXCEL("Reportes", "DESCARGAR_REPORTE_VENTAS_EXCEL", "descargó el reporte de ventas y productos en Excel"),
    MASCOTAS_EXCEL("Mascotas", "DESCARGAR_EXCEL_MASCOTAS", "descargó el listado de mascotas en Excel"),
    SINTESIS_CLINICA_IA_WORD("Historias Clínicas", "DESCARGAR_SINTESIS_CLINICA_IA", "descargó la síntesis clínica asistida por IA en Word");

    private final String modulo;
    private final String accion;
    private final String descripcion;

    TipoDescarga(String modulo, String accion, String descripcion) {
        this.modulo = modulo;
        this.accion = accion;
        this.descripcion = descripcion;
    }

    public String getModulo() {
        return modulo;
    }

    public String getAccion() {
        return accion;
    }

    public String getDescripcion() {
        return descripcion;
    }
}
