package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.SegundoFactorPlataforma;

@Repository
public interface SegundoFactorPlataformaRepository extends JpaRepository<SegundoFactorPlataforma, Integer> {

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SegundoFactorPlataforma s SET s.ultimoPaso = :paso "
         + "WHERE s.usuarioId = :usuarioId AND s.ultimoPaso < :paso")
    int reclamarPaso(@Param("usuarioId") Integer usuarioId, @Param("paso") long paso);
}
