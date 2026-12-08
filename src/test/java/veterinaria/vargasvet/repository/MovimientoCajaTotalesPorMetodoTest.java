package veterinaria.vargasvet.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import veterinaria.vargasvet.domain.entity.MovimientoCaja;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class MovimientoCajaTotalesPorMetodoTest {

    private static final List<MetodoPago> DIGITALES = List.of(MetodoPago.YAPE, MetodoPago.PLIN, MetodoPago.TARJETA);

    @Autowired private MovimientoCajaRepository repository;

    private void movimiento(long sesionId, TipoMovimiento tipo, MetodoPago metodo, String monto) {
        MovimientoCaja m = new MovimientoCaja();
        m.setSesionCajaId(sesionId);
        m.setTipo(tipo);
        m.setConcepto(tipo == TipoMovimiento.DEVOLUCION ? ConceptoMovimiento.CANCELACION_DEVOLUCION : ConceptoMovimiento.PAGO_CITA);
        m.setMonto(new BigDecimal(monto));
        m.setMetodoPago(metodo);
        m.setCompanyId(7);
        repository.save(m);
    }

    private BigDecimal total(List<MovimientoCajaRepository.TotalDigitalDeSesion> filas, long sesionId,
                             MetodoPago metodo, TipoMovimiento tipo) {
        return filas.stream()
                .filter(f -> f.getSesionId() == sesionId && f.getMetodoPago() == metodo && f.getTipo() == tipo)
                .map(MovimientoCajaRepository.TotalDigitalDeSesion::getTotal)
                .findFirst().orElse(null);
    }

    @Test
    void sumaPorSesionMetodoYTipoYExcluyeElEfectivo() {
        movimiento(55, TipoMovimiento.INGRESO, MetodoPago.YAPE, "80.00");
        movimiento(55, TipoMovimiento.INGRESO, MetodoPago.YAPE, "20.00");
        movimiento(55, TipoMovimiento.DEVOLUCION, MetodoPago.YAPE, "30.00");
        movimiento(55, TipoMovimiento.INGRESO, MetodoPago.TARJETA, "40.00");
        movimiento(55, TipoMovimiento.INGRESO, MetodoPago.EFECTIVO, "100.00");
        movimiento(56, TipoMovimiento.INGRESO, MetodoPago.PLIN, "10.00");
        movimiento(57, TipoMovimiento.INGRESO, MetodoPago.YAPE, "999.00");

        var filas = repository.totalesPorMetodoDeLasSesiones(List.of(55L, 56L), DIGITALES);

        assertThat(filas).hasSize(4);
        assertThat(total(filas, 55, MetodoPago.YAPE, TipoMovimiento.INGRESO)).isEqualByComparingTo("100.00");
        assertThat(total(filas, 55, MetodoPago.YAPE, TipoMovimiento.DEVOLUCION)).isEqualByComparingTo("30.00");
        assertThat(total(filas, 55, MetodoPago.TARJETA, TipoMovimiento.INGRESO)).isEqualByComparingTo("40.00");
        assertThat(total(filas, 56, MetodoPago.PLIN, TipoMovimiento.INGRESO)).isEqualByComparingTo("10.00");
        assertThat(filas).noneMatch(f -> f.getMetodoPago() == MetodoPago.EFECTIVO || f.getSesionId() == 57L);
    }
}
