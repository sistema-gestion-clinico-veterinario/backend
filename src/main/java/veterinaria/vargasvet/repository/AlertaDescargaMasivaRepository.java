package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import veterinaria.vargasvet.domain.entity.AlertaDescargaMasiva;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AlertaDescargaMasivaRepository extends JpaRepository<AlertaDescargaMasiva, Long> {

    Optional<AlertaDescargaMasiva> findFirstByCompanyIdAndUserIdAndRevisadaAtIsNullAndDetectadaAtGreaterThanEqualOrderByDetectadaAtDesc(
            Integer companyId, Integer userId, LocalDateTime desde);

    @Query("""
            SELECT a FROM AlertaDescargaMasiva a
            WHERE a.companyId = :companyId AND (:soloPendientes = false OR a.revisadaAt IS NULL)
            ORDER BY a.detectadaAt DESC
            """)
    List<AlertaDescargaMasiva> listar(@Param("companyId") Integer companyId,
                                      @Param("soloPendientes") boolean soloPendientes);

    long countByCompanyIdAndRevisadaAtIsNull(Integer companyId);

    Optional<AlertaDescargaMasiva> findByIdAndCompanyId(Long id, Integer companyId);
}
