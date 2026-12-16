package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;

@Data
@Entity
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Table(name = "segundo_factor_plataforma")
public class SegundoFactorPlataforma {
    @Id
    @EqualsAndHashCode.Include
    @Column(name = "usuario_id")
    private Integer usuarioId;

    @ToString.Exclude
    @Column(name = "secreto_cifrado", nullable = false, columnDefinition = "TEXT")
    private String secretoCifrado;

    @Column(nullable = false) private boolean activo;
    @Column(name = "ultimo_paso", nullable = false) private long ultimoPaso;
    @Column(name = "creado_at", nullable = false) private LocalDateTime creadoAt;
    @Column(name = "activado_at") private LocalDateTime activadoAt;
}
