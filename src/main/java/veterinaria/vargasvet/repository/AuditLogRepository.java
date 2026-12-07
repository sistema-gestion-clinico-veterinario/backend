package veterinaria.vargasvet.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.AuditLog;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    @Query("SELECT a FROM AuditLog a WHERE " +
            "(cast(:companyId as integer) IS NULL OR a.companyId = :companyId) AND " +
            "(:filtrarUsuario = false OR a.userId IN :usuarioIds) AND " +
            "(cast(:action as string) IS NULL OR a.action = :action) AND " +
            "(cast(:module as string) IS NULL OR a.module = :module) AND " +
            "(cast(:startDate as localdatetime) IS NULL OR a.timestamp >= :startDate) AND " +
            "(cast(:endDate as localdatetime) IS NULL OR a.timestamp <= :endDate)")
    Page<AuditLog> filterLogs(
            @Param("companyId") Integer companyId,
            @Param("filtrarUsuario") boolean filtrarUsuario,
            @Param("usuarioIds") java.util.Collection<Integer> usuarioIds,
            @Param("action") String action,
            @Param("module") String module,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            Pageable pageable);

    @Query("SELECT a FROM AuditLog a WHERE " +
            "(cast(:companyId as integer) IS NULL OR a.companyId = :companyId) AND " +
            "(:filtrarUsuario = false OR a.userId IN :usuarioIds) AND " +
            "(cast(:action as string) IS NULL OR a.action = :action) AND " +
            "(cast(:module as string) IS NULL OR a.module = :module) AND " +
            "(cast(:startDate as localdatetime) IS NULL OR a.timestamp >= :startDate) AND " +
            "(cast(:endDate as localdatetime) IS NULL OR a.timestamp <= :endDate)")
    Slice<AuditLog> exportarLogs(
            @Param("companyId") Integer companyId,
            @Param("filtrarUsuario") boolean filtrarUsuario,
            @Param("usuarioIds") java.util.Collection<Integer> usuarioIds,
            @Param("action") String action,
            @Param("module") String module,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            Pageable pageable);

    boolean existsByUserIdAndActionAndTimestampAfter(Integer userId, String action, LocalDateTime desde);

    @Query("SELECT DISTINCT a.details FROM AuditLog a WHERE a.action = :accion AND a.ipAddress = :ip "
            + "AND a.timestamp >= :desde")
    List<String> detallesDeUnaIpDesde(@Param("accion") String accion, @Param("ip") String ip,
                                      @Param("desde") LocalDateTime desde, Pageable limite);

    boolean existsByActionAndIpAddressAndTimestampGreaterThanEqual(String action, String ipAddress, LocalDateTime desde);

    long countByUserIdAndActionInAndTimestampGreaterThanEqual(Integer userId, java.util.Collection<String> acciones, LocalDateTime desde);

    List<AuditLog> findByBusinessTraceIdOrderByTimestampAsc(String businessTraceId);

    List<AuditLog> findByBusinessTraceIdAndCompanyIdOrderByTimestampAsc(
            String businessTraceId, Integer companyId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE AuditLog a SET a.userId = NULL WHERE a.companyId = :companyId AND a.userId = :userId")
    int desvincularPersona(@Param("companyId") Integer companyId, @Param("userId") Integer userId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE AuditLog a SET a.details = REPLACE(a.details, :viejo, :nuevo) "
            + "WHERE a.companyId = :companyId AND a.details LIKE CONCAT('%', :viejo, '%')")
    int reemplazarEnDetalle(@Param("companyId") Integer companyId, @Param("viejo") String viejo,
                            @Param("nuevo") String nuevo);
}
