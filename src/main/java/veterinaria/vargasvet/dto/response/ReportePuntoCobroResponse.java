package veterinaria.vargasvet.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record ReportePuntoCobroResponse(
        Long cajaId,
        String nombre,
        LocalDate desde,
        LocalDate hasta,
        Totales totales,
        Map<String, BigDecimal> ingresosPorMetodo,
        Vueltos vueltos,
        List<ProductoVendido> masVendidos,
        List<ProductoVendido> menosVendidos,
        List<Vendedor> vendedores,
        List<Turno> turnos,
        List<CajeroDePuntoResponse> asignados,
        List<Dia> porDia,
        List<Hora> porHora) {

    public record Totales(BigDecimal ingresos, BigDecimal egresos, BigDecimal devoluciones, BigDecimal saldo,
                          long cobros, long ventasDeProductos, long cobrosDeCitas, BigDecimal ticketPromedio,
                          long unidadesVendidas) {
    }

    public record Dia(LocalDate fecha, BigDecimal ingresos, BigDecimal egresos, long cobros) {
    }

    public record Hora(int hora, long cobros, BigDecimal ingresos) {
    }

    public record Vueltos(long operacionesConVuelto, BigDecimal totalVuelto) {
    }

    public record ProductoVendido(Long productoId, String nombre, long cantidad, BigDecimal monto) {
    }

    public record Vendedor(String email, String nombre, long cobros, BigDecimal ingresos) {
    }

    public record Turno(Long sesionId, String abiertaPor, String cerradaPor, LocalDateTime abiertaAt,
                        LocalDateTime cerradaAt, boolean abierta, BigDecimal montoApertura,
                        BigDecimal ingresos, BigDecimal egresos, BigDecimal devoluciones,
                        BigDecimal efectivoEsperado, BigDecimal efectivoContado, BigDecimal diferencia,
                        long cobros) {
    }
}
