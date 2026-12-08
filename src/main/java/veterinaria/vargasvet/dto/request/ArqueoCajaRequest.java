package veterinaria.vargasvet.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;
import java.util.Map;

@Data
public class ArqueoCajaRequest {
    @NotNull
    private Integer companyId;

    @NotNull
    @DecimalMin("0.00")
    @DecimalMax("100000.00")
    @Digits(integer = 6, fraction = 2, message = "El monto admite como máximo 2 decimales")
    private BigDecimal efectivoContado;

    private Map<MetodoPago, @NotNull @DecimalMin("0.00") @DecimalMax("100000.00")
            @Digits(integer = 6, fraction = 2, message = "El monto admite como máximo 2 decimales") BigDecimal> montosDigitales;

    @Size(max = 300)
    private String observaciones;

    private Long sesionId;
}
