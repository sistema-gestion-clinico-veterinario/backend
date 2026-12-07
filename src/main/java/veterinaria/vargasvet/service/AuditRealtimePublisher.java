package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import veterinaria.vargasvet.domain.entity.AuditLog;
import veterinaria.vargasvet.dto.AuditLogDTO;
import veterinaria.vargasvet.realtime.PublicadorTiempoReal;

@Component
@RequiredArgsConstructor
@Slf4j
public class AuditRealtimePublisher {

    private final PublicadorTiempoReal publicador;
    private final AuditLogVista vista;

    public void publishAfterCommit(AuditLog saved) {
        Runnable publish = () -> {
            try {
                AuditLogDTO dto = vista.aDto(saved);

                publicador.publicar("/topic/audit-logs", dto);

                if (saved.getCompanyId() != null) {
                    publicador.publicar("/topic/audit-logs/" + saved.getCompanyId(), dto);
                }
            } catch (Exception e) {
                log.warn("No se pudo publicar el evento de auditoría por WebSocket (auditId={})", saved.getId());
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish.run();
                }
            });
        } else {
            publish.run();
        }
    }
}
