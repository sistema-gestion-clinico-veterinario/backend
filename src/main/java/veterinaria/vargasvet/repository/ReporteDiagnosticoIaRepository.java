package veterinaria.vargasvet.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import veterinaria.vargasvet.domain.entity.ReporteDiagnosticoIa;
import java.util.List;
import java.util.Optional;

public interface ReporteDiagnosticoIaRepository extends JpaRepository<ReporteDiagnosticoIa, Long> {
    List<ReporteDiagnosticoIa> findByCompanyIdAndMascotaIdOrderByCreadoEnDesc(
            Integer companyId, Long mascotaId, Pageable pageable);
    Optional<ReporteDiagnosticoIa> findByIdAndCompanyIdAndMascotaId(
            Long id, Integer companyId, Long mascotaId);
}
