package veterinaria.vargasvet.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.AlertaDescargaMasiva;
import veterinaria.vargasvet.domain.enums.TipoDescarga;
import veterinaria.vargasvet.dto.response.AlertaDescargaMasivaResponse;
import veterinaria.vargasvet.dto.response.ResumenAlertasDescargaResponse;
import veterinaria.vargasvet.repository.AlertaDescargaMasivaRepository;
import veterinaria.vargasvet.repository.AuditLogRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
public class DescargasMasivasService {

    public static final String ACCION_EXPORTAR_AUDITORIA = "EXPORTAR_AUDITORIA";
    public static final String ACCION_DESCARGAR_ARCHIVO_CLINICO = "DESCARGAR_ARCHIVO_CLINICO";
    public static final String ACCION_ALERTA = "ALERTA_DESCARGA_MASIVA";
    public static final String ACCION_REVISION = "REVISAR_ALERTA_DESCARGA";

    static final Set<String> ACCIONES_DE_DESCARGA = Stream.concat(
            Arrays.stream(TipoDescarga.values()).map(TipoDescarga::getAccion),
            Stream.of(ACCION_EXPORTAR_AUDITORIA, ACCION_DESCARGAR_ARCHIVO_CLINICO)).collect(Collectors.toUnmodifiableSet());

    private final AuditLogRepository auditLogRepository;
    private final AlertaDescargaMasivaRepository alertaRepository;
    private final UsuarioRepository usuarioRepository;
    private final AuditLogService auditLogService;
    private final int umbral;
    private final int ventanaMinutos;

    public DescargasMasivasService(AuditLogRepository auditLogRepository,
                                   AlertaDescargaMasivaRepository alertaRepository,
                                   UsuarioRepository usuarioRepository,
                                   AuditLogService auditLogService,
                                   @Value("${softvet.descargas.umbral:30}") int umbral,
                                   @Value("${softvet.descargas.ventana-minutos:60}") int ventanaMinutos) {
        this.auditLogRepository = auditLogRepository;
        this.alertaRepository = alertaRepository;
        this.usuarioRepository = usuarioRepository;
        this.auditLogService = auditLogService;
        this.umbral = Math.max(1, umbral);
        this.ventanaMinutos = Math.max(1, ventanaMinutos);
    }

    @Transactional
    public void vigilar() {
        try {
            evaluar(SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentCompanyId());
        } catch (RuntimeException ex) {
            log.warn("No se pudo evaluar el volumen de descargas del usuario: {}", ex.getClass().getSimpleName());
        }
    }

    void evaluar(Integer usuarioId, Integer companyId) {
        if (usuarioId == null || companyId == null) {
            return;
        }
        LocalDateTime ahora = AppClock.now();
        LocalDateTime desde = ahora.minusMinutes(ventanaMinutos);
        long descargas = auditLogRepository.countByUserIdAndActionInAndTimestampGreaterThanEqual(
                usuarioId, ACCIONES_DE_DESCARGA, desde);
        if (descargas < umbral) {
            return;
        }
        var abierta = alertaRepository
                .findFirstByCompanyIdAndUserIdAndRevisadaAtIsNullAndDetectadaAtGreaterThanEqualOrderByDetectadaAtDesc(
                        companyId, usuarioId, desde);
        if (abierta.isPresent()) {
            AlertaDescargaMasiva alerta = abierta.get();
            alerta.setDescargas((int) descargas);
            alerta.setActualizadaAt(ahora);
            alertaRepository.save(alerta);
            return;
        }
        AlertaDescargaMasiva alerta = new AlertaDescargaMasiva();
        alerta.setCompanyId(companyId);
        alerta.setUserId(usuarioId);
        alerta.setDescargas((int) descargas);
        alerta.setUmbral(umbral);
        alerta.setVentanaMinutos(ventanaMinutos);
        alerta.setDetectadaAt(ahora);
        alerta.setActualizadaAt(ahora);
        alertaRepository.save(alerta);
        auditLogService.log(ACCION_ALERTA, "Seguridad",
                "Se detectaron " + descargas + " descargas de la persona con ID " + usuarioId
                        + " en " + ventanaMinutos + " minutos (umbral " + umbral + ").");
    }

    @Transactional(readOnly = true)
    public ResumenAlertasDescargaResponse listar(boolean soloPendientes) {
        Integer companyId = empresaActual();
        List<AlertaDescargaMasiva> alertas = alertaRepository.listar(companyId, soloPendientes);
        Map<Integer, String> correos = new HashMap<>();
        if (!alertas.isEmpty()) {
            for (Object[] fila : usuarioRepository.correosPorId(
                    alertas.stream().map(AlertaDescargaMasiva::getUserId).collect(Collectors.toSet()))) {
                correos.put((Integer) fila[0], (String) fila[1]);
            }
        }
        return new ResumenAlertasDescargaResponse(
                alertaRepository.countByCompanyIdAndRevisadaAtIsNull(companyId), umbral, ventanaMinutos,
                alertas.stream().map(a -> aRespuesta(a, correos.get(a.getUserId()))).toList());
    }

    @Transactional
    public AlertaDescargaMasivaResponse marcarRevisada(Long id) {
        Integer companyId = empresaActual();
        AlertaDescargaMasiva alerta = alertaRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new IllegalArgumentException("No se encontró la alerta indicada."));
        if (alerta.getRevisadaAt() == null) {
            alerta.setRevisadaAt(AppClock.now());
            alerta.setRevisadaPorId(SecurityUtils.getCurrentUserId());
            alertaRepository.save(alerta);
            auditLogService.log(ACCION_REVISION, "Seguridad",
                    "Se marcó como revisada la alerta de descargas de la persona con ID " + alerta.getUserId() + ".");
        }
        return aRespuesta(alerta, usuarioRepository.findById(alerta.getUserId()).map(u -> u.getEmail()).orElse(null));
    }

    private Integer empresaActual() {
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (companyId == null) {
            throw new AccessDeniedException("Seleccione una empresa");
        }
        return companyId;
    }

    private static AlertaDescargaMasivaResponse aRespuesta(AlertaDescargaMasiva a, String correo) {
        return new AlertaDescargaMasivaResponse(a.getId(), a.getUserId(), correo, a.getDescargas(), a.getUmbral(),
                a.getVentanaMinutos(), a.getDetectadaAt(), a.getActualizadaAt(), a.getRevisadaAt() != null, a.getRevisadaAt());
    }
}
