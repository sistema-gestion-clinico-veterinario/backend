package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.CajaCajero;

import java.util.Collection;
import java.util.List;

@Repository
public interface CajaCajeroRepository extends JpaRepository<CajaCajero, Long> {

    List<CajaCajero> findByCajaId(Long cajaId);

    List<CajaCajero> findByUsuarioIdAndCompanyId(Integer usuarioId, Integer companyId);

    boolean existsByCajaIdAndUsuarioId(Long cajaId, Integer usuarioId);

    void deleteByCajaIdAndUsuarioIdIn(Long cajaId, Collection<Integer> usuarioIds);
}
