package veterinaria.vargasvet.dto.response;

import lombok.Data;

@Data
public class ComprobanteOperacionResponse {
    private String tipo;
    private PagoResponse pago;
    private CuentaCitaResponse cuenta;
    private VentaLibreResponse venta;
}
