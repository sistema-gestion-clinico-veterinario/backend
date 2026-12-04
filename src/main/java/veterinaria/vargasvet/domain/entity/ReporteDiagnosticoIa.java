package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "reporte_diagnostico_ia")
public class ReporteDiagnosticoIa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "mascota_id", nullable = false) private Long mascotaId;
    @Column(name = "company_id", nullable = false) private Integer companyId;
    @Column(name = "creado_por_usuario_id", nullable = false) private Integer creadoPorUsuarioId;
    @Column(name = "creado_por_nombre", nullable = false, length = 200) private String creadoPorNombre;
    @Column(name = "creado_por_email", nullable = false, length = 255) private String creadoPorEmail;
    @Column(nullable = false, length = 80) private String rol;
    @Column(length = 80) private String escenario;
    @Column(name = "contenido_json", nullable = false, columnDefinition = "TEXT") private String contenidoJson;
    @Column(name = "creado_en", nullable = false) private LocalDateTime creadoEn;

    @PrePersist
    void crearFecha() {
        if (creadoEn == null) creadoEn = veterinaria.vargasvet.util.AppClock.now();
    }
}
