package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;

@Data
@Entity
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Table(name = "codigo_recuperacion_plataforma",
        uniqueConstraints = @UniqueConstraint(name = "uq_codigo_recuperacion_plataforma",
                columnNames = {"usuario_id", "codigo_hash"}))
public class CodigoRecuperacionPlataforma {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @EqualsAndHashCode.Include
    private Long id;

    @Column(name = "usuario_id", nullable = false) private Integer usuarioId;

    @ToString.Exclude
    @Column(name = "codigo_hash", nullable = false, length = 64)
    private String codigoHash;

    @Column(name = "creado_at", nullable = false) private LocalDateTime creadoAt;
    @Column(name = "usado_at") private LocalDateTime usadoAt;
}
