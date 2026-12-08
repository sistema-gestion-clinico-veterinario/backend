package veterinaria.vargasvet.dto.response;

import lombok.Data;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.PaymentStatus;
import veterinaria.vargasvet.domain.enums.ReceiptStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class PagoListResponse {
    private Long id;
    private Long citaId;
    private String numeroCita;
    private MetodoPago metodoPago;
    private String referenciaOperacion;
    private String ultimosDigitos;
    private BigDecimal monto;
    private BigDecimal montoRecibido;
    private BigDecimal cambio;
    private LocalDateTime fechaPago;
    private PaymentStatus estado;
    private ReceiptStatus receiptStatus;
    private String mascotaNombre;
    private String servicioNombre;
    private String veterinarioNombre;
    private String clienteNombre;
    private String estadoCita;
}
