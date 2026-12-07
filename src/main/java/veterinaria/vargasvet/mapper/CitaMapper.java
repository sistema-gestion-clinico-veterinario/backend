package veterinaria.vargasvet.mapper;

import org.springframework.stereotype.Component;
import veterinaria.vargasvet.domain.entity.Cita;
import veterinaria.vargasvet.dto.response.CitaResponse;
import java.util.List;

@Component
public class CitaMapper {

    public CitaResponse toResponse(Cita cita) {
        if (cita == null) {
            return null;
        }

        CitaResponse response = new CitaResponse();
        response.setId(cita.getId());
        response.setNumeroCita(cita.getNumeroCita());
        response.setBusinessTraceId(cita.getBusinessTraceId());
        response.setVersion(cita.getVersion());
        
        if (cita.getMascota() != null) {
            response.setMascotaId(cita.getMascota().getId());
            boolean porRegistrar = Boolean.TRUE.equals(cita.getMascota().getDatosPendientes());
            response.setDatosPendientes(porRegistrar);
            response.setMascotaNombre(porRegistrar
                    ? (cita.getReservaNombreMascota() == null || cita.getReservaNombreMascota().isBlank() ? "Mascota sin registrar" : cita.getReservaNombreMascota())
                    : cita.getMascota().getNombreCompleto());
            if (porRegistrar) {
                response.setReservaNombreContacto(cita.getReservaNombreContacto());
                response.setReservaTelefono(cita.getReservaTelefono());
            }
            if (cita.getMascota().getApoderado() != null) {
                response.setApoderadoId(cita.getMascota().getApoderado().getId());
                if (cita.getMascota().getApoderado().getUser() != null && !porRegistrar) {
                    response.setApoderadoNombre(cita.getMascota().getApoderado().getUser().getNombre() + " " + cita.getMascota().getApoderado().getUser().getApellido());
                    response.setApoderadoEmail(cita.getMascota().getApoderado().getUser().getEmail());
                }
            }
        }

        if (cita.getEmpleado() != null) {
            response.setVeterinarioId(cita.getEmpleado().getId());
            if (cita.getEmpleado().getUser() != null) {
                response.setVeterinarioNombre(cita.getEmpleado().getUser().getNombre() + " " + cita.getEmpleado().getUser().getApellido());
            }
        }

        if (cita.getServicio() != null) {
            response.setServicioId(cita.getServicio().getId());
            response.setServicioNombre(cita.getServicio().getNombre());
            veterinaria.vargasvet.domain.enums.TipoControlServicio tipoPreventivo =
                    cita.getServicio().getTipoControlPreventivo();
            boolean esPreventivo = tipoPreventivo != null
                    && tipoPreventivo != veterinaria.vargasvet.domain.enums.TipoControlServicio.NO_APLICA;
            response.setTipoControlPreventivo(esPreventivo ? tipoPreventivo.name() : null);
            response.setRequiereConsultaClinica(!esPreventivo && cita.getServicio().requiereConsultaClinica());
        } else {
            response.setRequiereConsultaClinica(true);
        }

        response.setMotivoCita(cita.getMotivoCita());
        response.setFechaHoraInicio(cita.getFechaHoraInicio());
        response.setFechaHoraFin(cita.getFechaHoraFin());
        response.setDuracionMinutos(cita.getDuracionMinutos());
        response.setEstado(cita.getEstado());
        response.setNotas(cita.getNotas());
        
        if (cita.getConsulta() != null) {
            response.setConsultaId(cita.getConsulta().getId());
        }

        response.setEsEmergencia(cita.getEsEmergencia());
        response.setFueraDeHorario(Boolean.TRUE.equals(cita.getFueraDeHorario()));
        response.setTotalServicio(cita.getTotalServicio());
        response.setMontoPagado(cita.getMontoPagado());
        response.setControlPreventivoIds(cita.getControlesPreventivos() == null ? List.of()
                : cita.getControlesPreventivos().stream().map(c -> c.getId()).toList());

        if (cita.getEmpleado() != null && cita.getEmpleado().getUser() != null
                && cita.getEmpleado().getCompany() != null) {
            response.setCompanyId(cita.getEmpleado().getCompany().getId());
        }

        return response;
    }
}
