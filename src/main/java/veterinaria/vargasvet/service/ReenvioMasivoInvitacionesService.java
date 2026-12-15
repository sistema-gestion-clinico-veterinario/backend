package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.exception.MailDeliveryException;
import veterinaria.vargasvet.repository.ApoderadoRepository;
import veterinaria.vargasvet.security.SecurityUtils;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReenvioMasivoInvitacionesService {

    static final int MAXIMO_POR_SOLICITUD = 50;

    private final ApoderadoRepository apoderadoRepository;
    private final ApoderadoService apoderadoService;
    private final AuditLogService auditLogService;

    public ReenvioMasivoInvitacionesResponse reenviarPendientes(Integer companyIdParam) {
        Integer companyId = resolverCompanyId(companyIdParam);
        List<Long> candidatos = apoderadoRepository.idsConInvitacionPendiente(companyId);

        int enviadas = 0;
        int omitidas = 0;
        int fallidas = 0;
        boolean hayMas = false;
        for (Long id : candidatos) {
            if (enviadas >= MAXIMO_POR_SOLICITUD) {
                hayMas = true;
                break;
            }
            try {
                apoderadoService.reenviarInvitacion(id);
                enviadas++;
            } catch (MailDeliveryException e) {
                fallidas++;
            } catch (IllegalArgumentException | IllegalStateException e) {
                omitidas++;
            } catch (RuntimeException e) {
                log.warn("No se reenvió la invitación del propietario {}: {}", id, e.getClass().getSimpleName());
                fallidas++;
            }
        }

        auditLogService.log(companyId, "REENVIAR_INVITACIONES_MASIVO", "Clientes",
                "Reenvío de invitaciones pendientes: " + enviadas + " enviadas, " + omitidas
                        + " omitidas, " + fallidas + " con error");
        return new ReenvioMasivoInvitacionesResponse(enviadas, omitidas, fallidas, hayMas);
    }

    private Integer resolverCompanyId(Integer companyIdParam) {
        if (SecurityUtils.isSuperAdmin()) {
            if (companyIdParam == null) {
                throw new IllegalArgumentException("El parámetro companyId es requerido para SUPER_ADMIN");
            }
            return companyIdParam;
        }
        return SecurityUtils.getCurrentCompanyId();
    }
}
