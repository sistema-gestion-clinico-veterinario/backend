package veterinaria.vargasvet.dto.response;

import lombok.Data;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;
import java.util.List;

@Data
public class DevolucionPendienteResponse {
    private Long citaId;
    private BigDecimal total;
    private List<PorMetodo> porMetodo;

    @Data
    public static class PorMetodo {
        private MetodoPago metodoPago;
        private BigDecimal monto;
        private boolean exigeReferencia;
    }
}
