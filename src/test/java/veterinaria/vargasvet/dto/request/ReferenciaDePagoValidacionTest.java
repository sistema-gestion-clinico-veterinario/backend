package veterinaria.vargasvet.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenciaDePagoValidacionTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private PagoRequest pago(MetodoPago metodo, String operacion, String digitos) {
        PagoRequest r = new PagoRequest();
        r.setCitaId(1L);
        r.setMetodoPago(metodo);
        r.setMontoRecibido(metodo == MetodoPago.EFECTIVO ? new BigDecimal("100.00") : null);
        r.setReferenciaOperacion(operacion);
        r.setUltimosDigitos(digitos);
        return r;
    }

    private VentaLibreRequest venta(MetodoPago metodo, String operacion, String digitos) {
        VentaLibreRequest r = new VentaLibreRequest();
        VentaLibreItemRequest item = new VentaLibreItemRequest();
        item.setProductoId(1L);
        item.setCantidad(1);
        r.setItems(List.of(item));
        r.setMetodoPago(metodo);
        r.setMontoRecibido(metodo == MetodoPago.EFECTIVO ? new BigDecimal("100.00") : null);
        r.setReferenciaOperacion(operacion);
        r.setUltimosDigitos(digitos);
        return r;
    }

    private <T> Set<String> mensajes(T request) {
        return validator.validate(request).stream().map(ConstraintViolation::getMessage).collect(Collectors.toSet());
    }

    @Test
    void elEfectivoNoNecesitaReferencia() {
        assertThat(mensajes(pago(MetodoPago.EFECTIVO, null, null))).isEmpty();
        assertThat(pago(MetodoPago.EFECTIVO, "12345678", "4242").referencia()).isEqualTo(ReferenciaPago.NINGUNA);
    }

    @Test
    void yapeYPlinExigenNumeroDeOperacion() {
        assertThat(mensajes(pago(MetodoPago.YAPE, null, null))).anyMatch(m -> m.contains("número de operación"));
        assertThat(mensajes(pago(MetodoPago.PLIN, "   ", null))).anyMatch(m -> m.contains("número de operación"));
        assertThat(mensajes(pago(MetodoPago.YAPE, "12345678", null))).isEmpty();
        assertThat(mensajes(pago(MetodoPago.PLIN, "AB-1234", null))).isEmpty();
    }

    @Test
    void elNumeroDeOperacionRechazaSimbolosYLongitudesFueraDeRango() {
        assertThat(mensajes(pago(MetodoPago.YAPE, "12", null))).anyMatch(m -> m.contains("de 4 a 30 caracteres"));
        assertThat(mensajes(pago(MetodoPago.YAPE, "12 34 56", null))).anyMatch(m -> m.contains("de 4 a 30 caracteres"));
        assertThat(mensajes(pago(MetodoPago.YAPE, "1234;DROP", null))).anyMatch(m -> m.contains("de 4 a 30 caracteres"));
        assertThat(mensajes(pago(MetodoPago.YAPE, "1".repeat(31), null))).isNotEmpty();
    }

    @Test
    void laTarjetaExigeAutorizacionYUltimosCuatroDigitos() {
        assertThat(mensajes(pago(MetodoPago.TARJETA, "A1B2C3", null))).anyMatch(m -> m.contains("últimos 4 dígitos"));
        assertThat(mensajes(pago(MetodoPago.TARJETA, "A1B2C3", "12"))).anyMatch(m -> m.contains("últimos 4 dígitos"));
        assertThat(mensajes(pago(MetodoPago.TARJETA, "A1B2C3", "12ab"))).anyMatch(m -> m.contains("últimos 4 dígitos"));
        assertThat(mensajes(pago(MetodoPago.TARJETA, null, "4242"))).anyMatch(m -> m.contains("número de operación"));
        assertThat(mensajes(pago(MetodoPago.TARJETA, "A1B2C3", "4242"))).isEmpty();
        assertThat(pago(MetodoPago.TARJETA, " A1B2C3 ", " 4242 ").referencia())
                .isEqualTo(new ReferenciaPago("A1B2C3", "4242"));
    }

    @Test
    void yapeNoGuardaUltimosDigitos() {
        assertThat(pago(MetodoPago.YAPE, "12345678", "4242").referencia())
                .isEqualTo(new ReferenciaPago("12345678", null));
    }

    @Test
    void laVentaDirectaAplicaLasMismasReglas() {
        assertThat(mensajes(venta(MetodoPago.YAPE, null, null))).anyMatch(m -> m.contains("número de operación"));
        assertThat(mensajes(venta(MetodoPago.TARJETA, "A1B2C3", null))).anyMatch(m -> m.contains("últimos 4 dígitos"));
        assertThat(mensajes(venta(MetodoPago.PLIN, "98765432", null))).isEmpty();
        assertThat(mensajes(venta(MetodoPago.EFECTIVO, null, null))).isEmpty();
    }
}
