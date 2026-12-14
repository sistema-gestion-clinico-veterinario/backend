package veterinaria.vargasvet.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import veterinaria.vargasvet.domain.entity.SesionCaja;
import veterinaria.vargasvet.domain.enums.EstadoSesionCaja;

import java.util.Optional;

public interface SesionCajaRepository extends JpaRepository<SesionCaja, Long> {
    Optional<SesionCaja> findFirstByCompanyIdAndEstadoOrderByAbiertaAtDesc(Integer companyId, EstadoSesionCaja estado);

    Page<SesionCaja> findByCompanyIdOrderByAbiertaAtDesc(Integer companyId, Pageable pageable);

    Optional<SesionCaja> findFirstByCajaIdAndEstado(Long cajaId, EstadoSesionCaja estado);

    java.util.List<SesionCaja> findAllByCompanyIdAndEstado(Integer companyId, EstadoSesionCaja estado);

    Optional<SesionCaja> findFirstByAbiertaPorUsuarioIdAndEstado(Integer usuarioId, EstadoSesionCaja estado);

    Optional<SesionCaja> findByIdAndCompanyId(Long id, Integer companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SesionCaja s WHERE s.cajaId = :cajaId AND s.estado = :estado")
    Optional<SesionCaja> bloquearPorCajaYEstado(@Param("cajaId") Long cajaId,
                                                @Param("estado") EstadoSesionCaja estado);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SesionCaja s WHERE s.id = :id AND s.companyId = :companyId")
    Optional<SesionCaja> bloquearPorIdYCompany(@Param("id") Long id, @Param("companyId") Integer companyId);
    @Query("SELECT s FROM SesionCaja s WHERE s.cajaId = :cajaId AND s.abiertaAt <= :hasta " +
           "AND (s.cerradaAt IS NULL OR s.cerradaAt >= :desde) ORDER BY s.abiertaAt DESC")
    java.util.List<SesionCaja> delPuntoEnElPeriodo(@Param("cajaId") Long cajaId,
                                                   @Param("desde") java.time.LocalDateTime desde,
                                                   @Param("hasta") java.time.LocalDateTime hasta);
}
