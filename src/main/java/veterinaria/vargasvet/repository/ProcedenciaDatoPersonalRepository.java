package veterinaria.vargasvet.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import veterinaria.vargasvet.domain.entity.ProcedenciaDatoPersonal;

import java.util.List;

public interface ProcedenciaDatoPersonalRepository extends JpaRepository<ProcedenciaDatoPersonal, Long> {

    List<ProcedenciaDatoPersonal> findByCompanyIdAndTitularUsuarioIdOrderByIdDesc(
            Integer companyId, Integer titularUsuarioId, Pageable pageable);
}
