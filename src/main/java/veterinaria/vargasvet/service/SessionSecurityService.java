package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.RefreshToken;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioEmpresaCredencial;
import veterinaria.vargasvet.repository.RefreshTokenRepository;
import veterinaria.vargasvet.repository.UsuarioEmpresaCredencialRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.RealtimeSubscriptionGuard;
import veterinaria.vargasvet.util.AppClock;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class SessionSecurityService {

    private final UsuarioRepository usuarioRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UsuarioEmpresaCredencialRepository credencialRepository;
    private final RealtimeSubscriptionGuard realtimeSubscriptionGuard;

    /** Invalida TODAS las sesiones de la persona, en todas sus empresas - para eventos
     * de seguridad realmente globales (ej. cambio de correo de acceso). Para un cambio
     * de contraseña o reset, que solo afecta a una empresa, usar
     * invalidateSessionsForCredential en su lugar. */
    @Transactional
    public void invalidateAllSessions(Usuario usuario) {
        List<UsuarioEmpresaCredencial> credenciales = credencialRepository.findAllByUsuarioId(usuario.getId());
        credenciales.forEach(c -> c.setCredentialsVersion(c.getCredentialsVersion() + 1L));
        credencialRepository.saveAll(credenciales);
        revokeRefreshTokens(usuario, AppClock.instantNow());
    }

    /** Invalida solo las sesiones abiertas con la empresa de esta credencial específica -
     * un cambio o reset de contraseña en la Empresa A no debe desloguear a la persona de
     * la Empresa B. Para SuperAdmin (credencial sin empresa) no hay otras sesiones que
     * distinguir, así que se revocan todas igual. */
    @Transactional
    public void invalidateSessionsForCredential(UsuarioEmpresaCredencial credencial) {
        credencial.setCredentialsVersion(credencial.getCredentialsVersion() + 1L);
        credencialRepository.save(credencial);
        if (credencial.getCompany() == null) {
            revokeRefreshTokens(credencial.getUsuario(), AppClock.instantNow());
        } else {
            invalidateSessionsForCompany(credencial.getUsuario(), credencial.getCompany());
        }
    }

    @Transactional
    public void invalidarSesionesDePlataforma(UsuarioEmpresaCredencial credencialDePlataforma) {
        if (credencialDePlataforma.getCompany() != null) {
            throw new IllegalArgumentException("La credencial indicada no es la de plataforma");
        }
        credencialDePlataforma.setCredentialsVersion(credencialDePlataforma.getCredentialsVersion() + 1L);
        credencialRepository.save(credencialDePlataforma);
        List<RefreshToken> activos = refreshTokenRepository
                .findAllByUsuarioAndCompanyIsNullAndRevokedAtIsNull(credencialDePlataforma.getUsuario());
        Instant revocadoEn = AppClock.instantNow();
        activos.forEach(token -> token.setRevokedAt(revocadoEn));
        refreshTokenRepository.saveAll(activos);
        closeRealtimeConnections(activos);
    }

    @Transactional
    public void revokeRefreshTokens(Usuario usuario, Instant revokedAt) {
        List<RefreshToken> activeTokens = refreshTokenRepository
                .findAllByUsuarioAndRevokedAtIsNull(usuario);
        activeTokens.forEach(token -> token.setRevokedAt(revokedAt));
        refreshTokenRepository.saveAll(activeTokens);
        closeRealtimeConnections(activeTokens);
    }

    /** Revoca solo las sesiones (refresh tokens) que el usuario estableció con esta
     * empresa. No toca usuario.credentialsVersion (eso invalidaría también los access
     * tokens de otras empresas donde el mismo usuario sigue activo) ni las sesiones de
     * otras empresas - uso pensado para suspender la relación de un apoderado con una
     * sola empresa sin desloguearlo de las demás. */
    @Transactional
    public void invalidateSessionsForCompany(Usuario usuario, Company company) {
        // Un parametro Company null en una query derivada de Spring Data genera
        // "company_id = NULL" en SQL, que nunca es verdadero para ninguna fila - sin este
        // caso especial, un SuperAdmin (sin empresa) no revocaria ningun refresh token.
        if (company == null) {
            revokeRefreshTokens(usuario, AppClock.instantNow());
            return;
        }
        List<RefreshToken> activeTokens = refreshTokenRepository
                .findAllByUsuarioAndCompanyAndRevokedAtIsNull(usuario, company);
        Instant revokedAt = AppClock.instantNow();
        activeTokens.forEach(token -> token.setRevokedAt(revokedAt));
        refreshTokenRepository.saveAll(activeTokens);
        closeRealtimeConnections(activeTokens);
    }

    /** Revoca de una vez las sesiones activas de todos los clientes (apoderados) de la empresa,
     * sin cargar cada sesión ni cada cliente. */
    @Transactional
    public void invalidateClientSessionsForCompany(Company company) {
        List<String> familyIds = refreshTokenRepository.findFamilyIdsActivasDeLosApoderados(company.getId());
        refreshTokenRepository.revocarActivasDeLosApoderados(company.getId(), AppClock.instantNow());
        familyIds.forEach(realtimeSubscriptionGuard::closeConnectionsOfSession);
    }

    /** Sin esto, una conexión en tiempo real de una sesión recién revocada seguiría abierta hasta la próxima revisión periódica. */
    private void closeRealtimeConnections(List<RefreshToken> revokedTokens) {
        revokedTokens.stream()
                .map(RefreshToken::getFamilyId)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(realtimeSubscriptionGuard::closeConnectionsOfSession);
    }
}
