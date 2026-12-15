package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import veterinaria.vargasvet.domain.enums.EstadoLoteReenvio;

import java.time.LocalDateTime;

@Data
@Entity
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Table(name = "reenvio_invitaciones_lote")
public class ReenvioInvitacionesLote {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @Column(name = "company_id", nullable = false) private Integer companyId;
    @Column(name = "solicitado_por_id") private Integer solicitadoPorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoLoteReenvio estado;

    @Column(nullable = false) private int total;
    @Column(nullable = false) private int procesadas;
    @Column(nullable = false) private int enviadas;
    @Column(nullable = false) private int omitidas;
    @Column(nullable = false) private int fallidas;

    @Column(columnDefinition = "text") private String resultados;

    @Column(name = "creado_at", nullable = false) private LocalDateTime creadoAt;
    @Column(name = "actualizado_at", nullable = false) private LocalDateTime actualizadoAt;
    @Column(name = "terminado_at") private LocalDateTime terminadoAt;
}
