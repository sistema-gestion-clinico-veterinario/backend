package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import veterinaria.vargasvet.domain.entity.ReenvioInvitacionesLote;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.Resultado;
import veterinaria.vargasvet.exception.MailDeliveryException;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.security.ActiveCompanyContext;
import veterinaria.vargasvet.security.SecurityUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import static veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.ENVIADA;
import static veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.FALLIDA;
import static veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.OMITIDA;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReenvioMasivoInvitacionesService {

    static final int MAXIMO_POR_SOLICITUD = 50;

    private final ApoderadoService apoderadoService;
    private final AuditLogService auditLogService;
    private final LoteReenvioInvitacionesStore lotes;
    private final EjecutorReenvioInvitaciones ejecutor;

    public ReenvioMasivoInvitacionesResponse iniciar(Integer companyIdParam, List<Long> idsSolicitados) {
        List<Long> ids = idsSolicitados == null ? List.of()
                : new ArrayList<>(new LinkedHashSet<>(idsSolicitados.stream().filter(Objects::nonNull).toList()));
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Selecciona al menos un cliente");
        }
        if (ids.size() > MAXIMO_POR_SOLICITUD) {
            throw new IllegalArgumentException("Puedes reenviar hasta " + MAXIMO_POR_SOLICITUD + " invitaciones por vez");
        }
        Integer companyId = resolverCompanyId(companyIdParam);

        ReenvioInvitacionesLote lote = lotes.crear(companyId, SecurityUtils.getCurrentUserId(), ids.size());
        Long loteId = lote.getId();
        try {
            ejecutor.ejecutar(() -> ActiveCompanyContext.ejecutarCon(companyId, () -> procesar(loteId, companyId, ids)));
        } catch (TaskRejectedException e) {
            lotes.interrumpir(loteId);
            throw new IllegalStateException("Hay demasiados envíos en proceso. Intenta de nuevo en unos minutos");
        }
        return lotes.respuesta(lote);
    }

    public ReenvioMasivoInvitacionesResponse consultar(Long loteId) {
        Integer empresa = SecurityUtils.isSuperAdmin() ? null : SecurityUtils.getCurrentCompanyId();
        if (!SecurityUtils.isSuperAdmin() && empresa == null) {
            throw new ResourceNotFoundException("No se encontró el envío de invitaciones");
        }
        return lotes.consultar(loteId, empresa);
    }

    void procesar(Long loteId, Integer companyId, List<Long> ids) {
        List<Resultado> resultados = new ArrayList<>(ids.size());
        int enviadas = 0;
        int omitidas = 0;
        int fallidas = 0;
        try {
            for (Long id : ids) {
                Resultado resultado = reenviarUna(id);
                resultados.add(resultado);
                switch (resultado.estado()) {
                    case ENVIADA -> enviadas++;
                    case OMITIDA -> omitidas++;
                    default -> fallidas++;
                }
                if (!lotes.registrarAvance(loteId, enviadas, omitidas, fallidas, resultados)) {
                    return;
                }
            }
            lotes.terminar(loteId);
            auditLogService.log(companyId, "REENVIAR_INVITACIONES_MASIVO", "Clientes",
                    "Reenvío de invitaciones a clientes seleccionados (" + ids.size() + "): " + enviadas + " enviadas, "
                            + omitidas + " omitidas, " + fallidas + " con error");
        } catch (RuntimeException e) {
            log.error("Se interrumpió el reenvío masivo de invitaciones {}: {}", loteId, e.getClass().getSimpleName());
            lotes.interrumpir(loteId);
        }
    }

    private Resultado reenviarUna(Long id) {
        try {
            apoderadoService.reenviarInvitacion(id);
            return new Resultado(id, ENVIADA, null);
        } catch (MailDeliveryException e) {
            return new Resultado(id, FALLIDA, e.getMessage());
        } catch (ResourceNotFoundException e) {
            return new Resultado(id, FALLIDA, "No se encontró el cliente");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new Resultado(id, OMITIDA, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("No se reenvió la invitación del propietario {}: {}", id, e.getClass().getSimpleName());
            return new Resultado(id, FALLIDA, "No se pudo enviar la invitación");
        }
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
