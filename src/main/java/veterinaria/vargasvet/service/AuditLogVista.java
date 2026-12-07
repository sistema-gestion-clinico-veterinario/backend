package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.AuditLog;
import veterinaria.vargasvet.dto.AuditLogDTO;
import veterinaria.vargasvet.repository.UsuarioRepository;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class AuditLogVista {

    private final UsuarioRepository usuarioRepository;

    @Transactional(readOnly = true)
    public List<AuditLogDTO> aDto(Collection<AuditLog> registros) {
        Set<Integer> ids = registros.stream().map(AuditLog::getUserId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Integer, String> correos = correosDe(ids);
        return registros.stream().map(r -> aDto(r, correos.get(r.getUserId()))).toList();
    }

    @Transactional(readOnly = true)
    public AuditLogDTO aDto(AuditLog registro) {
        Map<Integer, String> correos = registro.getUserId() == null
                ? Map.of() : correosDe(Set.of(registro.getUserId()));
        return aDto(registro, correos.get(registro.getUserId()));
    }

    private Map<Integer, String> correosDe(Collection<Integer> ids) {
        Map<Integer, String> correos = new HashMap<>();
        if (ids.isEmpty()) {
            return correos;
        }
        for (Object[] fila : usuarioRepository.correosPorId(ids)) {
            correos.put((Integer) fila[0], (String) fila[1]);
        }
        return correos;
    }

    private static AuditLogDTO aDto(AuditLog registro, String correo) {
        return AuditLogDTO.builder()
                .id(registro.getId())
                .timestamp(registro.getTimestamp() != null ? registro.getTimestamp().toString() : null)
                .userId(registro.getUserId())
                .userEmail(correo)
                .userRole(registro.getUserRole())
                .companyId(registro.getCompanyId())
                .companyName(registro.getCompanyName())
                .action(registro.getAction())
                .module(registro.getModule())
                .details(registro.getDetails())
                .ipAddress(registro.getIpAddress())
                .dispositivo(registro.getDispositivo())
                .correlationId(registro.getCorrelationId())
                .businessTraceId(registro.getBusinessTraceId())
                .entityType(registro.getEntityType())
                .entityId(registro.getEntityId())
                .previousValue(registro.getPreviousValue())
                .newValue(registro.getNewValue())
                .outcome(registro.getOutcome())
                .build();
    }
}
