package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;

@Data
public class PagoRequest {

    @NotNull(message = "El ID de la cita es obligatorio")
    private Long citaId;

    @NotNull(message = "El método de pago es obligatorio")
    private MetodoPago metodoPago;


    @DecimalMin(value = "0.01", message = "El monto a pagar debe ser mayor a 0")
    @DecimalMax(value = "50000.00", message = "El monto a pagar no debe superar S/ 50,000.00")
    private BigDecimal monto;

    @DecimalMin(value = "0.01", message = "El monto recibido debe ser mayor a 0")
    @DecimalMax(value = "10000.00", message = "El efectivo recibido no debe superar S/ 10,000.00")
    private BigDecimal montoRecibido;

    @Size(max = 30, message = "El número de operación no debe superar 30 caracteres")
    private String referenciaOperacion;

    @Size(max = 4, message = "Indique solo los últimos 4 dígitos de la tarjeta")
    private String ultimosDigitos;

    @AssertTrue(message = "El monto recibido es obligatorio para pagos en efectivo")
    public boolean isMontoEfectivoValido() {
        return metodoPago != MetodoPago.EFECTIVO || montoRecibido != null;
    }

    @AssertTrue(message = "Indique el número de operación (en tarjeta, el número de autorización del POS)")
    public boolean isReferenciaOperacionPresente() {
        return ReferenciaPago.operacionPresente(metodoPago, referenciaOperacion);
    }

    @AssertTrue(message = "El número de operación solo admite letras, números y guiones, de 4 a 30 caracteres")
    public boolean isReferenciaOperacionConFormatoValido() {
        return ReferenciaPago.operacionConFormato(referenciaOperacion);
    }

    @AssertTrue(message = "Para pagos con tarjeta indique los últimos 4 dígitos, solo números")
    public boolean isUltimosDigitosValidos() {
        return ReferenciaPago.ultimosDigitosValidos(metodoPago, ultimosDigitos);
    }

    public ReferenciaPago referencia() {
        return ReferenciaPago.de(metodoPago, referenciaOperacion, ultimosDigitos);
    }

    @AssertTrue(message = "El método de pago debe ser Efectivo, Yape, Plin o Tarjeta")
    public boolean isMetodoPagoPermitido() {
        return metodoPago == null
                || metodoPago == MetodoPago.EFECTIVO
                || metodoPago == MetodoPago.YAPE
                || metodoPago == MetodoPago.PLIN
                || metodoPago == MetodoPago.TARJETA;
    }
}
