package veterinaria.vargasvet.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.Apoderado;
import veterinaria.vargasvet.domain.enums.EstadoAccesoPortalPropietario;

import java.time.LocalDateTime;

@Repository
public interface ApoderadoRepository extends JpaRepository<Apoderado, Long> {

    java.util.Optional<Apoderado> findFirstByCompany_IdAndDatosPendientesTrue(Integer companyId);

    @Query("SELECT a.id FROM Apoderado a WHERE a.company.id = :companyId AND a.estado = true "
         + "AND a.estadoAccesoPortal = veterinaria.vargasvet.domain.enums.EstadoAccesoPortalPropietario.INVITACION_PENDIENTE "
         + "ORDER BY a.id")
    java.util.List<Long> idsConInvitacionPendiente(@Param("companyId") Integer companyId);

    @Query("SELECT a FROM Apoderado a WHERE a.id = :id AND a.company.id = :companyId")
    java.util.Optional<Apoderado> findByIdAndCompanyId(@Param("id") Long id,
                                                        @Param("companyId") Integer companyId);

    @Query(value = "SELECT a FROM Apoderado a JOIN a.user u " +
                   "WHERE a.company.id = :companyId " +
                   "AND a.datosPendientes = false " +
                   "AND (:nombre IS NULL OR LOWER(CAST(CONCAT(u.nombre, ' ', u.apellido) AS text)) LIKE LOWER(CAST(CONCAT('%', REPLACE(CAST(:nombre AS text), ' ', '%'), '%') AS text))) " +
                   "AND (:numeroDocumento IS NULL OR a.numeroDocumento LIKE CAST(CONCAT('%', :numeroDocumento, '%') AS text)) " +
                   "ORDER BY u.apellido ASC, u.nombre ASC",
           countQuery = "SELECT COUNT(a) FROM Apoderado a JOIN a.user u " +
                        "WHERE a.company.id = :companyId " +
                        "AND a.datosPendientes = false " +
                        "AND (:nombre IS NULL OR LOWER(CAST(CONCAT(u.nombre, ' ', u.apellido) AS text)) LIKE LOWER(CAST(CONCAT('%', REPLACE(CAST(:nombre AS text), ' ', '%'), '%') AS text))) " +
                        "AND (:numeroDocumento IS NULL OR a.numeroDocumento LIKE CAST(CONCAT('%', :numeroDocumento, '%') AS text))")
    Page<Apoderado> buscar(@Param("companyId") Integer companyId,
                           @Param("nombre") String nombre,
                           @Param("numeroDocumento") String numeroDocumento,
                           Pageable pageable);

    /** Empresa puntual: uso normal en un contexto de sesion (JWT companyId), donde
     * como mucho hay UNA fila Apoderado activa para ese (usuario, empresa). */
    @Query("SELECT a FROM Apoderado a WHERE a.user.id = :userId AND a.company.id = :companyId")
    java.util.Optional<Apoderado> findByUserIdAndCompanyId(@Param("userId") Integer userId,
                                                            @Param("companyId") Integer companyId);

    /** Lista completa: para cuando de verdad se necesitan TODAS las empresas donde
     * es cliente activo (ej. CompanyMembershipService, selector de empresa). */
    @Query("SELECT a FROM Apoderado a WHERE a.user.id = :userId AND a.estado = true")
    java.util.List<Apoderado> findAllActiveByUserId(@Param("userId") Integer userId);

    @Query("SELECT a FROM Apoderado a WHERE a.company.id = :companyId")
    java.util.List<Apoderado> findByCompanyId(@Param("companyId") Integer companyId);

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE Apoderado a
            SET a.estadoAccesoPortal = :estado,
                a.accesoPortalModificadoEn = :cuando,
                a.accesoPortalModificadoPor = :quien,
                a.updatedAt = :cuando
            WHERE a.company.id = :companyId
            """)
    int cambiarEstadoAccesoPortalDeLaEmpresa(@Param("companyId") Integer companyId,
                                             @Param("estado") EstadoAccesoPortalPropietario estado,
                                             @Param("cuando") LocalDateTime cuando,
                                             @Param("quien") String quien);

    /** Reactiva en bloque solamente a los propietarios que ya pueden autenticarse
     * con una credencial válida de esta empresa. No crea contraseñas ni invitaciones. */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE apoderado a
               SET estado_acceso_portal = 'ACTIVO',
                   acceso_portal_modificado_en = :cuando,
                   acceso_portal_modificado_por = :quien,
                   updated_at = :cuando
             WHERE a.company_id = :companyId
               AND a.estado = true
               AND a.estado_acceso_portal = 'REVOCADO'
               AND EXISTS (
                    SELECT 1
                      FROM usuario u
                      JOIN usuario_empresa_credencial c
                        ON c.usuario_id = u.id
                       AND c.company_id = :companyId
                     WHERE u.id = a.user_id
                       AND u.activo = true
                       AND u.email_verified = true
                       AND (c.password_changed = true OR c.activada_con_google = true)
               )
            """, nativeQuery = true)
    int reactivarPropietariosConCredencialDeLaEmpresa(@Param("companyId") Integer companyId,
                                                       @Param("cuando") LocalDateTime cuando,
                                                       @Param("quien") String quien);

    java.util.Optional<Apoderado> findFirstByCompany_IdOrderByIdAsc(Integer companyId);

    java.util.Optional<Apoderado> findFirstByOrderByIdAsc();

    boolean existsByUserId(Integer userId);
    boolean existsByUserIdAndEstadoTrue(Integer userId);
    boolean existsByUserIdAndCompanyId(Integer userId, Integer companyId);
    boolean existsByUserIdAndCompanyIdAndEstadoTrue(Integer userId, Integer companyId);
    boolean existsByUserIdAndCompanyIdAndEstadoTrueAndEstadoAccesoPortal(
            Integer userId, Integer companyId,
            veterinaria.vargasvet.domain.enums.EstadoAccesoPortalPropietario estadoAccesoPortal);
    boolean existsByUserIdAndCompanyIdAndEstadoFalseAndTipoInactividad(
            Integer userId, Integer companyId, veterinaria.vargasvet.domain.enums.TipoInactividad tipoInactividad);
}
