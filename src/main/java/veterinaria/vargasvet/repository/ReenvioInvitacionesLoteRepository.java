package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.ReenvioInvitacionesLote;
import veterinaria.vargasvet.domain.enums.EstadoLoteReenvio;

import java.time.LocalDateTime;

@Repository
public interface ReenvioInvitacionesLoteRepository extends JpaRepository<ReenvioInvitacionesLote, Long> {

    boolean existsByCompanyIdAndEstado(Integer companyId, EstadoLoteReenvio estado);

    @Modifying
    @Query("UPDATE ReenvioInvitacionesLote l SET l.estado = veterinaria.vargasvet.domain.enums.EstadoLoteReenvio.INTERRUMPIDO, "
         + "l.terminadoAt = :ahora WHERE l.companyId = :companyId "
         + "AND l.estado = veterinaria.vargasvet.domain.enums.EstadoLoteReenvio.EN_CURSO AND l.actualizadoAt < :limite")
    int interrumpirVencidos(@Param("companyId") Integer companyId, @Param("limite") LocalDateTime limite,
                            @Param("ahora") LocalDateTime ahora);
}
