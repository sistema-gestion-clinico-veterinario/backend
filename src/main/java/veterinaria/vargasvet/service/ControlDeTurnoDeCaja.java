package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.repository.CajaCajeroRepository;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class ControlDeTurnoDeCaja {

    private final CajaCajeroRepository cajaCajeroRepository;
    private final EmpleadoRepository empleadoRepository;
    private final TurnoDeCajero turnoDeCajero;
    private final AuditLogService auditLogService;

    public void validarApertura(Caja caja, Integer companyId) {
        var asignados = cajaCajeroRepository.findByCajaId(caja.getId());
        if (asignados.isEmpty()) {
            return;
        }
        Integer usuarioId = SecurityUtils.getCurrentUserId();
        boolean asignado = usuarioId != null && asignados.stream().anyMatch(a -> usuarioId.equals(a.getUsuarioId()));
        TurnoDeCajero.Estado turno = asignado ? turnoDe(usuarioId, companyId) : null;
        if (turno != null && turno.dentro()) {
            return;
        }
        String motivo = motivo(caja, asignado, turno);
        if (SecurityUtils.isAdmin() || SecurityUtils.isSuperAdmin()) {
            auditLogService.log(companyId, "ABRIR_CAJA_FUERA_DE_TURNO", "Caja",
                    "El administrador abrió «" + caja.getNombre() + "» fuera de turno: " + motivo);
            return;
        }
        throw new IllegalArgumentException(asignado
                ? "Estás fuera de tu horario de trabajo (" + turno.tramosDeHoy() + "). "
                        + "Solo un administrador puede abrir la caja fuera de turno."
                : "No eres cajero de «" + caja.getNombre() + "». Pide a un administrador que te asigne.");
    }

    private TurnoDeCajero.Estado turnoDe(Integer usuarioId, Integer companyId) {
        Optional<Empleado> empleado = empleadoRepository.findByUserIdAndCompanyIdAndEstadoTrue(usuarioId, companyId);
        return empleado.map(e -> turnoDeCajero.de(e.getId(), AppClock.now()))
                .orElse(new TurnoDeCajero.Estado(false, false, java.util.List.of(), null));
    }

    private static String motivo(Caja caja, boolean asignado, TurnoDeCajero.Estado turno) {
        if (!asignado) {
            return "no está asignado como cajero de ese punto";
        }
        return turno.tieneHorario() ? "su horario de hoy es " + turno.tramosDeHoy() : "no tiene horario cargado";
    }
}
