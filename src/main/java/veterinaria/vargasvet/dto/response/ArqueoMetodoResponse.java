package veterinaria.vargasvet.dto.response;

import lombok.Data;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;

@Data
public class ArqueoMetodoResponse {
    private MetodoPago metodoPago;
    private BigDecimal esperado;
    private BigDecimal declarado;
    private BigDecimal diferencia;
}
