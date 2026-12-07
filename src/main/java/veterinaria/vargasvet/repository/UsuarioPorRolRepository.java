package veterinaria.vargasvet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioPorRol;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;

import java.util.List;
import java.util.Optional;

public interface UsuarioPorRolRepository extends JpaRepository<UsuarioPorRol, Integer> {

    List<UsuarioPorRol> findByUsuarioId(Integer usuarioId);

    @Query("""
            SELECT upr
            FROM UsuarioPorRol upr
            JOIN FETCH upr.rol r
            LEFT JOIN FETCH r.company
            WHERE upr.usuario.id = :usuarioId
              AND upr.company.id = :companyId
              AND r.scope = :scope
            """)
    List<UsuarioPorRol> findByUsuarioIdAndCompanyIdAndRoleScope(
            @Param("usuarioId") Integer usuarioId,
            @Param("companyId") Integer companyId,
            @Param("scope") RoleScope scope);

    @Query("""
            SELECT upr
            FROM UsuarioPorRol upr
            JOIN FETCH upr.usuario u
            JOIN FETCH upr.rol r
            WHERE upr.company.id = :companyId
              AND r.scope = :scope
              AND r.activo = true
            ORDER BY u.apellido, u.nombre, r.name
            """)
    List<UsuarioPorRol> findActiveAssignmentsByCompanyIdAndRoleScope(
            @Param("companyId") Integer companyId,
            @Param("scope") RoleScope scope);

    @Query("""
            SELECT COUNT(upr)
            FROM UsuarioPorRol upr
            WHERE upr.usuario.id = :usuarioId
              AND upr.company.id = :companyId
              AND upr.rol.scope <> :scope
            """)
    long countByUsuarioIdAndCompanyIdAndRoleScopeNot(
            @Param("usuarioId") Integer usuarioId,
            @Param("companyId") Integer companyId,
            @Param("scope") RoleScope scope);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UsuarioPorRol upr WHERE upr.usuario.id = :usuarioId")
    void deleteByUsuarioId(@Param("usuarioId") Integer usuarioId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UsuarioPorRol upr WHERE upr.usuario.id = :usuarioId AND upr.company.id = :companyId")
    void deleteByUsuarioIdAndCompanyId(@Param("usuarioId") Integer usuarioId, @Param("companyId") Integer companyId);

    @Modifying(flushAutomatically = true)
    @Query("""
            DELETE FROM UsuarioPorRol upr
            WHERE upr.usuario.id = :usuarioId
              AND upr.company.id = :companyId
              AND upr.rol.scope = :scope
            """)
    void deleteByUsuarioIdAndCompanyIdAndRoleScope(
            @Param("usuarioId") Integer usuarioId,
            @Param("companyId") Integer companyId,
            @Param("scope") RoleScope scope);

    @Query("""
            SELECT upr
            FROM UsuarioPorRol upr
            JOIN FETCH upr.rol rol
            LEFT JOIN FETCH rol.company
            LEFT JOIN FETCH upr.company
            WHERE upr.usuario.id = :usuarioId
              AND rol.id = :rolId
              AND rol.activo = true
              AND ((:companyId IS NULL AND upr.company IS NULL)
                   OR (:companyId IS NOT NULL AND upr.company.id = :companyId))
            """)
    Optional<UsuarioPorRol> findActiveAssignmentByUsuarioIdAndRoleIdAndCompanyId(
            @Param("usuarioId") Integer usuarioId,
            @Param("rolId") Integer rolId,
            @Param("companyId") Integer companyId
    );

    /** Personas con un rol activo de ese propósito asignado dentro de la empresa (upr.company es la fuente de verdad). */
    @Query("""
            SELECT DISTINCT upr.usuario
            FROM UsuarioPorRol upr
            JOIN upr.rol r
            WHERE upr.company.id = :companyId
              AND r.purpose = :purpose
              AND r.activo = true
            """)
    List<Usuario> findUsersWithActiveRolePurpose(@Param("companyId") Integer companyId,
                                                 @Param("purpose") RolePurpose purpose);

    /** Personas con un rol activo de ese propósito en cualquier empresa; sirve para el rol de plataforma, que no
     * pertenece a una empresa concreta. */
    @Query("""
            SELECT DISTINCT upr.usuario
            FROM UsuarioPorRol upr
            JOIN upr.rol r
            WHERE r.purpose = :purpose
              AND r.activo = true
            """)
    List<Usuario> findUsersWithActiveRolePurposeInAnyCompany(@Param("purpose") RolePurpose purpose);

    @Query("""
            SELECT COUNT(upr) > 0
            FROM UsuarioPorRol upr
            JOIN upr.rol r
            WHERE upr.usuario.id = :usuarioId
              AND upr.company.id = :companyId
              AND r.scope = :scope
              AND r.activo = true
            """)
    boolean existsActiveRoleScope(@Param("usuarioId") Integer usuarioId,
                                  @Param("companyId") Integer companyId,
                                  @Param("scope") RoleScope scope);

    @Query("""
            SELECT COUNT(upr) > 0
            FROM UsuarioPorRol upr
            WHERE upr.usuario.id = :usuarioId
              AND upr.rol.id = :rolId
              AND ((:companyId IS NULL AND upr.company IS NULL)
                   OR (:companyId IS NOT NULL AND upr.company.id = :companyId))
            """)
    boolean existsByUsuarioIdAndRolIdAndCompanyId(
            @Param("usuarioId") Integer usuarioId,
            @Param("rolId") Integer rolId,
            @Param("companyId") Integer companyId);

    /** Usado para decidir si el "ámbito" (STAFF/CLIENT) de un rol se puede seguir editando:
     * solo mientras nadie lo tenga asignado. */
    boolean existsByRolId(Integer rolId);

    /** r.company vs. upr.company deben coincidir por construccion (se valida al crear
     * la asignacion), asi que upr.company.id es la fuente de verdad aqui - ya no
     * depende de u.company.id (ambiguo desde que un Usuario puede tener mas de una
     * empresa activa). */
    @Query("""
            SELECT COUNT(upr) > 0
            FROM UsuarioPorRol upr
            JOIN upr.usuario u
            JOIN upr.rol r
            WHERE u.email = :email
              AND r.name = :roleName
              AND r.activo = true
              AND (r.company IS NULL OR r.company.id = upr.company.id)
            """)
    boolean hasActiveAssignedRole(@Param("email") String email, @Param("roleName") String roleName);

    @Query("SELECT upr FROM UsuarioPorRol upr WHERE upr.usuario.id = :usuarioId")
    List<UsuarioPorRol> findConPermisosByUsuarioId(Integer usuarioId);

    @Query("""
            SELECT DISTINCT upr
            FROM UsuarioPorRol upr
            JOIN FETCH upr.rol rol
            LEFT JOIN FETCH upr.permisos permiso
            LEFT JOIN FETCH permiso.vista vista
            LEFT JOIN FETCH vista.ventana
            WHERE upr.usuario.id = :usuarioId
              AND (:rolActivo IS NULL OR rol.name = :rolActivo)
            """)
    List<UsuarioPorRol> findByUsuarioIdAndRolActivoWithPermisos(
            @Param("usuarioId") Integer usuarioId,
            @Param("rolActivo") String rolActivo
    );

}
