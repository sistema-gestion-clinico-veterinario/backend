package veterinaria.vargasvet.dto.response;

import lombok.Data;
import veterinaria.vargasvet.domain.enums.EstadoCita;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class CitaResponse {
    private Long id;
    private String numeroCita;
    private String businessTraceId;
    private Long version;
    private Long mascotaId;
    private String mascotaNombre;
    private Long apoderadoId;
    private String apoderadoNombre;
    private String apoderadoEmail;
    /** Solo al crear, reprogramar, reasignar o cancelar: el aviso al cliente no pudo ir por correo. */
    private Boolean requiereAvisoManual;
    private String telefonoAviso;
    private Long veterinarioId;
    private String veterinarioNombre;
    private Long servicioId;
    private String servicioNombre;
    private Boolean requiereConsultaClinica;
    private String tipoControlPreventivo;
    private String motivoCita;
    private LocalDateTime fechaHoraInicio;
    private LocalDateTime fechaHoraFin;
    private Integer duracionMinutos;
    private EstadoCita estado;
    private String notas;
    private Long consultaId;
    private Boolean esEmergencia;
    private Boolean fueraDeHorario;
    private Boolean datosPendientes;
    private String reservaNombreContacto;
    private String reservaTelefono;
    private BigDecimal totalServicio;
    private BigDecimal montoPagado;
    private Integer companyId;
    private List<Long> controlPreventivoIds;
}
