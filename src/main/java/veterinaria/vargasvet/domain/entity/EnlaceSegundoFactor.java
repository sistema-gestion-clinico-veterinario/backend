package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;

@Data
@Entity
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Table(name = "enlace_segundo_factor")
public class EnlaceSegundoFactor {
    @Id
    @ToString.Exclude
    @EqualsAndHashCode.Include
    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    @Column(name = "usuario_id", nullable = false) private Integer usuarioId;
    @Column(name = "expira_at", nullable = false) private LocalDateTime expiraAt;
    @Column(name = "usado_at") private LocalDateTime usadoAt;
}
