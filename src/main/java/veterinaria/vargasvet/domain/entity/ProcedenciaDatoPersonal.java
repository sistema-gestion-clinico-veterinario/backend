package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;
import veterinaria.vargasvet.domain.enums.EventoProcedencia;
import veterinaria.vargasvet.domain.enums.FinalidadProcedencia;
import veterinaria.vargasvet.domain.enums.FuenteDatoPersonal;

import java.time.LocalDateTime;

@Data
@Entity
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Table(name = "procedencia_dato_personal")
public class ProcedenciaDatoPersonal {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false) private Integer companyId;
    @Column(name = "titular_usuario_id", nullable = false, updatable = false) private Integer titularUsuarioId;
    @Column(name = "actor_usuario_id", updatable = false) private Integer actorUsuarioId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private EventoProcedencia evento;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private FuenteDatoPersonal fuente;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40, updatable = false)
    private FinalidadProcedencia finalidad;

    @Column(nullable = false, length = 400, updatable = false) private String datos;
    @Column(name = "constancia_aviso_id", updatable = false) private Long constanciaAvisoId;
    @Column(name = "registrado_en", nullable = false, updatable = false) private LocalDateTime registradoEn;
}
