package veterinaria.vargasvet.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "caja_cajero", uniqueConstraints = @UniqueConstraint(name = "uq_caja_cajero", columnNames = {"caja_id", "usuario_id"}))
public class CajaCajero {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "caja_id", nullable = false)
    private Long cajaId;

    @Column(name = "usuario_id", nullable = false)
    private Integer usuarioId;

    @Column(name = "company_id", nullable = false)
    private Integer companyId;

    @Column(name = "asignado_at", nullable = false)
    private LocalDateTime asignadoAt;

    @Column(name = "asignado_por", length = 150)
    private String asignadoPor;
}
