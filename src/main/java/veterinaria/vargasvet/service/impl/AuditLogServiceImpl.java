package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import veterinaria.vargasvet.domain.entity.AuditLog;
import veterinaria.vargasvet.repository.AuditLogRepository;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.util.CorreoEnTexto;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.security.ClientIpResolver;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.AuditRealtimePublisher;
import java.time.LocalDateTime;
import java.util.Optional;
import org.slf4j.MDC;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuditLogServiceImpl implements AuditLogService {

    private static final java.util.List<Integer> SIN_FILTRO = java.util.List.of(-1);
    private static final String ATRIBUTO_NOMBRE_EMPRESA = AuditLogServiceImpl.class.getName() + ".nombreEmpresa.";

    private final AuditLogRepository auditLogRepository;
    private final AuditRealtimePublisher auditRealtimePublisher;
    private final CompanyRepository companyRepository;
    private final ClientIpResolver clientIpResolver;
    private final UsuarioRepository usuarioRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private jakarta.servlet.http.HttpServletRequest httpServletRequest;

    @Override
    @Transactional
    public void log(String action, String module, String details) {
        log(null, action, module, details);
    }

    @Override
    @Transactional
    public void log(Integer companyId, String action, String module, String details) {
        Integer userId = SecurityUtils.getCurrentUserId();
        

        String role = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null) {
            role = auth.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .filter(a -> a.startsWith("ROLE_"))
                    .findFirst()
                    .orElse(null);
        }

        String ip = getClientIp();

        // Resolver nombre de empresa
        String companyName = null;
        Integer finalCompanyId = companyId;
        if (finalCompanyId == null) {
            finalCompanyId = SecurityUtils.getCurrentCompanyId();
        }

        if (finalCompanyId != null) {
            try {
                companyName = nombreDeLaEmpresa(finalCompanyId);
            } catch (Exception e) {
                log.warn("No se pudo resolver el nombre de empresa para auditoría (companyId={})", finalCompanyId);
            }
        }

        // Determinar el origen (desde dónde se originó la llamada en el frontend)
        String finalDetails = details;
        if (httpServletRequest != null) {
            String referer = httpServletRequest.getHeader("Referer");
            if (referer == null) {
                referer = httpServletRequest.getHeader("referer");
            }
            if (referer != null) {
                String refLower = referer.toLowerCase();
                String detailsSuffix = "";
                
                if (refLower.contains("/dashboard")) {
                    detailsSuffix = " desde el panel (Dashboard).";
                } else if (refLower.contains("/mascotas")) {
                    detailsSuffix = " desde la sección de Mascotas.";
                } else if (refLower.contains("/citas/agenda") || refLower.contains("/citas")) {
                    detailsSuffix = " desde la agenda de Citas.";
                } else if (refLower.contains("/admin/clientes")) {
                    detailsSuffix = " desde el mantenedor de Clientes.";
                } else if (refLower.contains("/admin/empleados")) {
                    detailsSuffix = " desde el mantenedor de Empleados.";
                } else if (refLower.contains("/admin/auditoria")) {
                    detailsSuffix = " desde la sección de Auditoría.";
                }
                
                if (!detailsSuffix.isEmpty() && finalDetails != null) {
                    if (finalDetails.endsWith(".")) {
                        finalDetails = finalDetails.substring(0, finalDetails.length() - 1);
                    }
                    finalDetails = finalDetails + detailsSuffix;
                }
            }
        }

        log(userId, role, finalCompanyId, companyName, action, module, finalDetails, ip);
    }

    @Override
    @Transactional
    public void log(Integer userId, String role, Integer companyId, String companyName, String action, String module, String details, String ipAddress) {
        AuditLog auditLog = AuditLog.builder()
                .timestamp(veterinaria.vargasvet.util.AppClock.now())
                .userId(userId)
                .userRole(role)
                .companyId(companyId)
                .companyName(companyName)
                .action(action)
                .module(module)
                .details(CorreoEnTexto.retirar(details))
                .ipAddress(ipAddress != null ? ipAddress : getClientIp())
                .dispositivo(getDispositivo())
                .correlationId(MDC.get("correlationId"))
                .outcome("SUCCESS")
                .build();

        AuditLog saved = auditLogRepository.save(auditLog);
        auditRealtimePublisher.publishAfterCommit(saved);
    }

    @Override
    @Transactional
    public void logBusiness(Integer companyId, String action, String module, String details,
                            String businessTraceId, String entityType, String entityId,
                            String previousValue, String newValue) {
        Integer userId = SecurityUtils.getCurrentUserId();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String role = auth == null ? null : auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .findFirst()
                .orElse(null);
        Integer resolvedCompanyId = companyId != null ? companyId : SecurityUtils.getCurrentCompanyId();
        String companyName = resolvedCompanyId == null ? null : nombreDeLaEmpresa(resolvedCompanyId);

        AuditLog saved = auditLogRepository.save(AuditLog.builder()
                .timestamp(veterinaria.vargasvet.util.AppClock.now())
                .userId(userId)
                .userRole(role)
                .companyId(resolvedCompanyId)
                .companyName(companyName)
                .action(action)
                .module(module)
                .details(CorreoEnTexto.retirar(details))
                .ipAddress(getClientIp())
                .dispositivo(getDispositivo())
                .correlationId(MDC.get("correlationId"))
                .businessTraceId(businessTraceId)
                .entityType(entityType)
                .entityId(entityId)
                .previousValue(CorreoEnTexto.retirar(previousValue))
                .newValue(CorreoEnTexto.retirar(newValue))
                .outcome("SUCCESS")
                .build());
        auditRealtimePublisher.publishAfterCommit(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AuditLog> getLogs(Integer companyId, String correoContiene, String action, String module, LocalDateTime startDate, LocalDateTime endDate, Pageable pageable) {
        Integer resolvedCompanyId = SecurityUtils.isSuperAdmin()
                ? companyId
                : SecurityUtils.getCurrentCompanyId();
        if (!SecurityUtils.isSuperAdmin() && resolvedCompanyId == null) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "El usuario autenticado no tiene una empresa asignada");
        }
        java.util.List<Integer> usuarios = usuariosPorCorreo(correoContiene);
        if (usuarios != null && usuarios.isEmpty()) {
            return Page.empty(pageable);
        }
        return auditLogRepository.filterLogs(resolvedCompanyId, usuarios != null,
                usuarios != null ? usuarios : SIN_FILTRO, action, module, startDate, endDate, pageable);
    }

    @Override
    public java.util.List<AuditLog> exportLogs(Integer companyId, String correoContiene, String action, String module, LocalDateTime startDate, LocalDateTime endDate, Pageable pageable) {
        Integer resolvedCompanyId = SecurityUtils.isSuperAdmin()
                ? companyId
                : SecurityUtils.getCurrentCompanyId();
        if (!SecurityUtils.isSuperAdmin() && resolvedCompanyId == null) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "El usuario autenticado no tiene una empresa asignada");
        }
        java.util.List<Integer> usuarios = usuariosPorCorreo(correoContiene);
        if (usuarios != null && usuarios.isEmpty()) {
            return java.util.List.of();
        }
        return auditLogRepository.exportarLogs(resolvedCompanyId, usuarios != null,
                usuarios != null ? usuarios : SIN_FILTRO, action, module, startDate, endDate, pageable).getContent();
    }

    private java.util.List<Integer> usuariosPorCorreo(String correoContiene) {
        if (correoContiene == null || correoContiene.isBlank()) {
            return null;
        }
        return usuarioRepository.idsPorCorreoQueContiene(correoContiene.trim());
    }

    private String nombreDeLaEmpresa(Integer companyId) {
        RequestAttributes solicitud = RequestContextHolder.getRequestAttributes();
        String atributo = ATRIBUTO_NOMBRE_EMPRESA + companyId;
        if (solicitud != null && solicitud.getAttribute(atributo, RequestAttributes.SCOPE_REQUEST) instanceof Optional<?> guardado) {
            return (String) guardado.orElse(null);
        }
        String nombre = companyRepository.findById(companyId).map(Company::getName).orElse(null);
        if (solicitud != null) {
            solicitud.setAttribute(atributo, Optional.ofNullable(nombre), RequestAttributes.SCOPE_REQUEST);
        }
        return nombre;
    }

    private String getDispositivo() {
        if (httpServletRequest == null) return null;
        try {
            return veterinaria.vargasvet.util.DispositivoInfo.describir(httpServletRequest.getHeader("User-Agent"));
        } catch (Exception e) {
            return null;
        }
    }

    private String getClientIp() {
        if (httpServletRequest == null) return null;
        try {
            return clientIpResolver.resolve(httpServletRequest);
        } catch (Exception e) {
            return null;
        }
    }
}
