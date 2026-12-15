package veterinaria.vargasvet.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import veterinaria.vargasvet.domain.entity.MovimientoCaja;
import veterinaria.vargasvet.domain.entity.Purchase;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class MovimientoCajaReportePuntoTest {

    private static final LocalDateTime DESDE = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final LocalDateTime HASTA = LocalDateTime.of(2026, 12, 31, 23, 59);
    private static final LocalDateTime DENTRO = LocalDateTime.of(2026, 12, 10, 10, 0);

    @Autowired private MovimientoCajaRepository movimientos;
    @Autowired private PurchaseRepository purchases;

    private MovimientoCaja guardar(long sesionId, TipoMovimiento tipo, ConceptoMovimiento concepto, MetodoPago metodo,
                                   String monto, String quien, Long citaId, Long purchaseId, LocalDateTime fecha) {
        MovimientoCaja m = new MovimientoCaja();
        m.setSesionCajaId(sesionId);
        m.setTipo(tipo);
        m.setConcepto(concepto);
        m.setMetodoPago(metodo);
        m.setMonto(new BigDecimal(monto));
        m.setRegistradoPor(quien);
        m.setCitaId(citaId);
        m.setPurchaseId(purchaseId);
        m.setFecha(fecha);
        m.setCompanyId(7);
        return movimientos.save(m);
    }

    @Test
    void totalesDelPuntoAgrupanPorTurnoCajeroTipoConceptoYMetodoDentroDelPeriodo() {
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", null, 5L, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "20.00", "ana@x.pe", null, 6L, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.YAPE, "15.00", "ana@x.pe", null, 7L, DENTRO);
        guardar(1, TipoMovimiento.EGRESO, ConceptoMovimiento.GASTO_OPERATIVO, MetodoPago.EFECTIVO, "10.00", "ana@x.pe", null, null, DENTRO);
        guardar(2, TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA, MetodoPago.TARJETA, "80.00", "luis@x.pe", 9L, null, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "999.00", "ana@x.pe", null, 8L, DESDE.minusDays(1));
        guardar(3, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "500.00", "otro@x.pe", null, 9L, DENTRO);

        var filas = movimientos.totalesDelPunto(List.of(1L, 2L), DESDE, HASTA);

        assertThat(filas).hasSize(4);
        var efectivo = filas.stream().filter(f -> f.getSesionId() == 1L && f.getMetodoPago() == MetodoPago.EFECTIVO
                && f.getTipo() == TipoMovimiento.INGRESO).findFirst().orElseThrow();
        assertThat(efectivo.getCantidad()).isEqualTo(2L);
        assertThat(efectivo.getTotal()).isEqualByComparingTo("50.00");
        assertThat(efectivo.getRegistradoPor()).isEqualTo("ana@x.pe");
        assertThat(filas).noneMatch(f -> f.getSesionId() == 3L);
    }

    @Test
    void lasCitasCobradasExcluyenLasQueFueronDevueltas() {
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA, MetodoPago.EFECTIVO, "50.00", "ana@x.pe", 100L, null, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA, MetodoPago.EFECTIVO, "70.00", "ana@x.pe", 101L, null, DENTRO);
        guardar(1, TipoMovimiento.DEVOLUCION, ConceptoMovimiento.CANCELACION_DEVOLUCION, MetodoPago.EFECTIVO, "70.00", "ana@x.pe", 101L, null, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", 102L, null, DESDE.minusDays(2));

        assertThat(movimientos.citasCobradasEnElPunto(List.of(1L), DESDE, HASTA)).containsExactly(100L);
    }

    @Test
    void lasComprasDeVentasSonLasDeIngresosDeProductosDelPeriodo() {
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", null, 5L, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", 3L, 6L, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", null, 7L, DESDE.minusDays(1));

        assertThat(movimientos.comprasDeVentasDelPunto(List.of(1L), DESDE, HASTA)).containsExactly(5L);
    }

    private Purchase compra(String total, String recibido) {
        Purchase p = new Purchase();
        p.setTotal(new BigDecimal(total));
        p.setMontoRecibido(recibido == null ? null : new BigDecimal(recibido));
        p.setCreatedAt(DENTRO);
        return purchases.save(p);
    }

    @Test
    void elVueltoEsLoRecibidoMenosElTotalSoloEnPagosEnEfectivo() {
        Purchase conVuelto = compra("50.00", "100.00");
        Purchase exacto = compra("40.00", "40.00");
        Purchase sinDato = compra("25.00", null);
        Purchase digital = compra("60.00", "100.00");
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "50.00", "ana@x.pe", null, conVuelto.getId(), DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "40.00", "ana@x.pe", null, exacto.getId(), DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "25.00", "ana@x.pe", null, sinDato.getId(), DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.YAPE, "60.00", "ana@x.pe", null, digital.getId(), DENTRO);

        Object[] fila = movimientos.vueltosDelPunto(List.of(1L), DESDE, HASTA).get(0);

        assertThat(((Number) fila[0]).longValue()).isEqualTo(1L);
        assertThat(new BigDecimal(fila[1].toString())).isEqualByComparingTo("50.00");
    }

    @Test
    void lasSeriesPorDiaSeparanIngresosYEgresosYOmitenDevoluciones() {
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", null, 5L, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.YAPE, "20.00", "ana@x.pe", null, 6L, DENTRO.plusHours(2));
        guardar(1, TipoMovimiento.EGRESO, ConceptoMovimiento.GASTO_OPERATIVO, MetodoPago.EFECTIVO, "10.00", "ana@x.pe", null, null, DENTRO);
        guardar(1, TipoMovimiento.DEVOLUCION, ConceptoMovimiento.CANCELACION_DEVOLUCION, MetodoPago.EFECTIVO, "99.00", "ana@x.pe", 1L, null, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "40.00", "ana@x.pe", null, 7L, DENTRO.plusDays(1));
        guardar(2, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "500.00", "otro@x.pe", null, 8L, DENTRO);

        var filas = movimientos.totalesPorDia(List.of(1L), DESDE, HASTA);

        assertThat(filas).hasSize(3);
        var ingresoDelDia = filas.stream().filter(f -> f.getTipo() == TipoMovimiento.INGRESO
                && f.getDia().equals(DENTRO.toLocalDate())).findFirst().orElseThrow();
        assertThat(ingresoDelDia.getCantidad()).isEqualTo(2L);
        assertThat(ingresoDelDia.getTotal()).isEqualByComparingTo("50.00");
        assertThat(filas).noneMatch(f -> f.getTipo() == TipoMovimiento.DEVOLUCION);
        assertThat(filas.stream().filter(f -> f.getTipo() == TipoMovimiento.EGRESO).findFirst().orElseThrow().getTotal())
                .isEqualByComparingTo("10.00");
    }

    @Test
    void lasSeriesPorHoraAgrupanSoloIngresosPorHoraDelDia() {
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "30.00", "ana@x.pe", null, 5L, DENTRO);
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "20.00", "ana@x.pe", null, 6L, DENTRO.plusMinutes(30));
        guardar(1, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, "15.00", "ana@x.pe", null, 7L, DENTRO.plusHours(5));
        guardar(1, TipoMovimiento.EGRESO, ConceptoMovimiento.GASTO_OPERATIVO, MetodoPago.EFECTIVO, "99.00", "ana@x.pe", null, null, DENTRO);

        var filas = movimientos.totalesPorHora(List.of(1L), DESDE, HASTA);

        assertThat(filas).hasSize(2);
        var diez = filas.stream().filter(f -> f.getHora() == 10).findFirst().orElseThrow();
        assertThat(diez.getCantidad()).isEqualTo(2L);
        assertThat(diez.getTotal()).isEqualByComparingTo("50.00");
        assertThat(filas.stream().filter(f -> f.getHora() == 15).findFirst().orElseThrow().getTotal()).isEqualByComparingTo("15.00");
    }
}
