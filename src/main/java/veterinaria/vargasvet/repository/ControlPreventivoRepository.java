package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import veterinaria.vargasvet.domain.entity.ControlPreventivo;
import veterinaria.vargasvet.domain.enums.EstadoControlPreventivo;
import veterinaria.vargasvet.domain.enums.TipoControlPreventivo;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface ControlPreventivoRepository extends JpaRepository<ControlPreventivo, Long> {
    List<ControlPreventivo> findByMascotaIdOrderByFechaRecomendadaDesc(Long mascotaId);
    List<ControlPreventivo> findByCitaSuspendeId(Long citaId);
    List<ControlPreventivo> findByMascotaIdAndTipoAndEstadoInOrderByFechaRecomendadaAsc(
            Long mascotaId, TipoControlPreventivo tipo, Collection<EstadoControlPreventivo> estados);
    boolean existsByMascotaIdAndTipoAndEstadoIn(Long mascotaId, TipoControlPreventivo tipo,
                                                Collection<EstadoControlPreventivo> estados);
    boolean existsByMascotaIdAndTipoVacunaIdAndFechaRecomendadaAndEstadoIn(
            Long mascotaId, Long tipoVacunaId, LocalDate fechaRecomendada,
            Collection<EstadoControlPreventivo> estados);
    boolean existsByMascotaIdAndTipoAndNombreControlIgnoreCaseAndFechaRecomendadaAndEstadoIn(
            Long mascotaId, TipoControlPreventivo tipo, String nombreControl, LocalDate fechaRecomendada,
            Collection<EstadoControlPreventivo> estados);

    @Query("SELECT cp FROM ControlPreventivo cp " +
           "JOIN FETCH cp.mascota m JOIN FETCH m.apoderado a JOIN FETCH a.user u " +
           "WHERE cp.fechaRecomendada <= :hasta AND cp.estado IN :estados " +
           "AND m.activo = true")
    List<ControlPreventivo> findReminderCandidates(@Param("hasta") LocalDate hasta,
                                                   @Param("estados") Collection<EstadoControlPreventivo> estados);

    @Query("SELECT cp FROM ControlPreventivo cp " +
           "JOIN FETCH cp.mascota m JOIN FETCH m.apoderado a JOIN FETCH a.user u " +
           "WHERE a.company.id = :companyId " +
           "AND cp.fechaRecomendada BETWEEN :desde AND :hasta " +
           "AND cp.estado IN :estados " +
           "AND m.activo = true AND u.activo = true AND u.emailVerified = true")
    List<ControlPreventivo> findProximosByCompany(@Param("companyId") Integer companyId,
                                                  @Param("desde") LocalDate desde,
                                                  @Param("hasta") LocalDate hasta,
                                                  @Param("estados") Collection<EstadoControlPreventivo> estados);

    @Query("SELECT cp FROM ControlPreventivo cp " +
           "JOIN FETCH cp.mascota m JOIN FETCH m.apoderado a JOIN FETCH a.user u " +
           "WHERE a.company.id = :companyId " +
           "AND cp.estado IN :estados " +
           "AND m.activo = true AND u.activo = true " +
           "ORDER BY cp.fechaRecomendada ASC")
    List<ControlPreventivo> findPendientesByCompany(@Param("companyId") Integer companyId,
                                                     @Param("estados") Collection<EstadoControlPreventivo> estados);

    @Query("SELECT cp FROM ControlPreventivo cp " +
           "WHERE cp.mascota.id = :mascotaId " +
           "AND cp.estado IN :estados " +
           "ORDER BY cp.fechaRecomendada ASC")
    List<ControlPreventivo> findNextPendingByMascota(@Param("mascotaId") Long mascotaId,
                                                       @Param("estados") Collection<EstadoControlPreventivo> estados);

    @Query("SELECT cp FROM ControlPreventivo cp " +
           "WHERE cp.mascota.id IN :mascotaIds AND cp.estado IN :estados " +
           "ORDER BY cp.mascota.id, cp.fechaRecomendada ASC")
    List<ControlPreventivo> findPendingByMascotas(@Param("mascotaIds") Collection<Long> mascotaIds,
                                                   @Param("estados") Collection<EstadoControlPreventivo> estados);

    @Query("SELECT cp FROM ControlPreventivo cp " +
           "JOIN FETCH cp.mascota m JOIN FETCH m.apoderado a JOIN FETCH a.user u " +
           "WHERE a.company.id = :companyId AND cp.fechaRecomendada BETWEEN :desde AND :hasta " +
           "AND cp.estado IN :estados AND m.activo = true AND u.activo = true AND u.emailVerified = true " +
           "ORDER BY cp.fechaRecomendada ASC")
    List<ControlPreventivo> findProximosByCompany(@Param("companyId") Integer companyId,
                                                   @Param("desde") LocalDate desde,
                                                   @Param("hasta") LocalDate hasta,
                                                   @Param("estados") Collection<EstadoControlPreventivo> estados,
                                                   Pageable pageable);
}
