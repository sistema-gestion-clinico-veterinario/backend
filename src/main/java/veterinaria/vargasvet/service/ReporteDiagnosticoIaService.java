package veterinaria.vargasvet.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.ReporteDiagnosticoIa;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.dto.request.GuardarReporteIaRequest;
import veterinaria.vargasvet.dto.response.ReporteIaDetalleResponse;
import veterinaria.vargasvet.dto.response.ReporteIaResumenResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.MascotaRepository;
import veterinaria.vargasvet.repository.ReporteDiagnosticoIaRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ReporteDiagnosticoIaService {
    private static final int MAX_JSON_CHARS = 12_000_000;
    private final ReporteDiagnosticoIaRepository repository;
    private final MascotaRepository mascotaRepository;
    private final UsuarioRepository usuarioRepository;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;

    @Transactional
    public ReporteIaDetalleResponse guardar(Long mascotaId, GuardarReporteIaRequest request) {
        Integer companyId = exigirEmpresaYMascota(mascotaId);
        Integer userId = SecurityUtils.getCurrentUserId();
        Usuario usuario = usuarioRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        String json = serializar(request);
        ReporteDiagnosticoIa entity = new ReporteDiagnosticoIa();
        entity.setMascotaId(mascotaId);
        entity.setCompanyId(companyId);
        entity.setCreadoPorUsuarioId(userId);
        entity.setCreadoPorNombre(nombreCompleto(usuario));
        entity.setCreadoPorEmail(usuario.getEmail());
        List<String> roles = SecurityUtils.getCurrentRoleNames().stream()
                .map(role -> role.replaceFirst("^ROLE_", ""))
                .toList();
        entity.setRol(roles.isEmpty()
                ? (SecurityUtils.getCurrentRolePurpose() == null ? "USUARIO" : SecurityUtils.getCurrentRolePurpose().name())
                : String.join(", ", roles));
        entity.setEscenario(request.escenario());
        entity.setContenidoJson(json);
        ReporteDiagnosticoIa saved = repository.save(entity);
        auditLogService.log(companyId, "GUARDAR_REPORTE_IA", "Historias Clínicas",
                "Se guardó el reporte IA " + saved.getId() + " de la mascota " + mascotaId);
        return detalle(saved);
    }

    @Transactional(readOnly = true)
    public List<ReporteIaResumenResponse> listar(Long mascotaId) {
        Integer companyId = exigirEmpresaYMascota(mascotaId);
        return repository.findByCompanyIdAndMascotaIdOrderByCreadoEnDesc(
                companyId, mascotaId, PageRequest.of(0, 50)).stream().map(this::resumen).toList();
    }

    @Transactional(readOnly = true)
    public ReporteIaDetalleResponse obtener(Long mascotaId, Long reporteId) {
        Integer companyId = exigirEmpresaYMascota(mascotaId);
        return repository.findByIdAndCompanyIdAndMascotaId(reporteId, companyId, mascotaId)
                .map(this::detalle)
                .orElseThrow(() -> new ResourceNotFoundException("Reporte de IA no encontrado"));
    }

    private Integer exigirEmpresaYMascota(Long mascotaId) {
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (companyId == null || mascotaRepository.findByIdAndCompanyId(mascotaId, companyId).isEmpty()) {
            throw new ResourceNotFoundException("Mascota no encontrada");
        }
        return companyId;
    }

    private String serializar(GuardarReporteIaRequest request) {
        try {
            String json = objectMapper.writeValueAsString(request.contenido());
            if (json.length() > MAX_JSON_CHARS) {
                throw new IllegalArgumentException("El reporte supera el tamaño máximo permitido");
            }
            return json;
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("El contenido del reporte no es válido", ex);
        }
    }

    private String nombreCompleto(Usuario usuario) {
        String nombre = ((usuario.getNombre() == null ? "" : usuario.getNombre()) + " "
                + (usuario.getApellido() == null ? "" : usuario.getApellido())).trim();
        return nombre.isBlank() ? usuario.getEmail() : nombre;
    }

    private ReporteIaResumenResponse resumen(ReporteDiagnosticoIa e) {
        return new ReporteIaResumenResponse(e.getId(), e.getMascotaId(), e.getEscenario(),
                e.getCreadoPorNombre(), e.getCreadoPorEmail(), e.getRol(), e.getCreadoEn());
    }

    private ReporteIaDetalleResponse detalle(ReporteDiagnosticoIa e) {
        try {
            return new ReporteIaDetalleResponse(e.getId(), e.getMascotaId(), e.getEscenario(),
                    e.getCreadoPorNombre(), e.getCreadoPorEmail(), e.getRol(), e.getCreadoEn(),
                    objectMapper.readTree(e.getContenidoJson()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("El reporte guardado está dañado", ex);
        }
    }
}
