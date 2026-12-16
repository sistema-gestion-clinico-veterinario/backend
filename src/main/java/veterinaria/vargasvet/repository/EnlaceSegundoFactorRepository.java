package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.EnlaceSegundoFactor;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface EnlaceSegundoFactorRepository extends JpaRepository<EnlaceSegundoFactor, String> {

    @Query("SELECT e FROM EnlaceSegundoFactor e WHERE e.tokenHash = :hash AND e.usadoAt IS NULL AND e.expiraAt > :ahora")
    Optional<EnlaceSegundoFactor> findVigente(@Param("hash") String hash, @Param("ahora") LocalDateTime ahora);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE EnlaceSegundoFactor e SET e.usadoAt = :ahora "
         + "WHERE e.tokenHash = :hash AND e.usadoAt IS NULL AND e.expiraAt > :ahora")
    int consumir(@Param("hash") String hash, @Param("ahora") LocalDateTime ahora);

    void deleteByUsuarioId(Integer usuarioId);

    void deleteByExpiraAtBefore(LocalDateTime limite);
}
