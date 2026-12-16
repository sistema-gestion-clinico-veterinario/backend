package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.CodigoRecuperacionPlataforma;

import java.time.LocalDateTime;

@Repository
public interface CodigoRecuperacionPlataformaRepository extends JpaRepository<CodigoRecuperacionPlataforma, Long> {

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE CodigoRecuperacionPlataforma c SET c.usadoAt = :ahora "
         + "WHERE c.usuarioId = :usuarioId AND c.codigoHash = :hash AND c.usadoAt IS NULL")
    int marcarUsado(@Param("usuarioId") Integer usuarioId, @Param("hash") String hash,
                    @Param("ahora") LocalDateTime ahora);

    long countByUsuarioIdAndUsadoAtIsNull(Integer usuarioId);

    void deleteByUsuarioId(Integer usuarioId);
}
