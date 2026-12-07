package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Table(name = "alertas_descarga_masiva")
public class AlertaDescargaMasiva {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @Column(name = "company_id", nullable = false) private Integer companyId;
    @Column(name = "user_id", nullable = false) private Integer userId;
    @Column(nullable = false) private int descargas;
    @Column(nullable = false) private int umbral;
    @Column(name = "ventana_minutos", nullable = false) private int ventanaMinutos;
    @Column(name = "detectada_at", nullable = false) private LocalDateTime detectadaAt;
    @Column(name = "actualizada_at", nullable = false) private LocalDateTime actualizadaAt;
    @Column(name = "revisada_at") private LocalDateTime revisadaAt;
    @Column(name = "revisada_por_id") private Integer revisadaPorId;
}
