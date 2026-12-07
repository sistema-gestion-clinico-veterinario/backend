package veterinaria.vargasvet.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogDTO {
    private Long id;
    private String timestamp;
    private Integer userId;
    private String userEmail;
    private String userRole;
    private Integer companyId;
    private String companyName;
    private String action;
    private String module;
    private String details;
    private String ipAddress;
    private String dispositivo;
    private String correlationId;
    private String businessTraceId;
    private String entityType;
    private String entityId;
    private String previousValue;
    private String newValue;
    private String outcome;
}
