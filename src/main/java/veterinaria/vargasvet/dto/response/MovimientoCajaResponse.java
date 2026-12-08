package veterinaria.vargasvet.dto.response;

import lombok.Data;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class MovimientoCajaResponse {

    private Long id;
    private TipoMovimiento tipo;
    private ConceptoMovimiento concepto;
    private BigDecimal monto;
    private MetodoPago metodoPago;
    private String referenciaOperacion;
    private String ultimosDigitos;
    private Long citaId;
    private String descripcion;
    private LocalDateTime fecha;
    private String registradoPor;
    private String registradoPorNombre;
    private String puntoCobro;
    private Integer companyId;
}
