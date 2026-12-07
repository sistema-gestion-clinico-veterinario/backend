package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Cita;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.domain.entity.Mascota;
import veterinaria.vargasvet.dto.request.CitaRequest;
import veterinaria.vargasvet.dto.request.ReservaRapidaRequest;
import veterinaria.vargasvet.dto.response.CitaResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.mapper.CitaMapper;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.security.SecurityUtils;

@Service
@RequiredArgsConstructor
public class CitaReservaRapidaService {

    private final EmpleadoRepository empleadoRepository;
    private final CitaRepository citaRepository;
    private final CitaService citaService;
    private final CitaMapper citaMapper;
    private final PacientePorRegistrarService pacientePorRegistrar;
    private final AuditLogService auditLogService;

    @Transactional
    public CitaResponse reservar(ReservaRapidaRequest request) {
        Empleado veterinario = empleadoRepository.findById(request.getVeterinarioId())
                .orElseThrow(() -> new ResourceNotFoundException("Veterinario no encontrado con ID: " + request.getVeterinarioId()));
        Company company = veterinario.getCompany();
        if (company == null) {
            throw new IllegalArgumentException("El veterinario no pertenece a una clínica");
        }
        if (!SecurityUtils.isSuperAdmin() && !company.getId().equals(SecurityUtils.getCurrentCompanyId())) {
            throw new IllegalArgumentException("No tienes permiso para asignar citas a veterinarios de otra clínica");
        }

        Mascota porRegistrar = pacientePorRegistrar.paraEmpresa(company);

        CitaRequest cita = new CitaRequest();
        cita.setMascotaId(porRegistrar.getId());
        cita.setVeterinarioId(request.getVeterinarioId());
        cita.setServicioId(request.getServicioId());
        cita.setFechaHoraInicio(request.getFechaHoraInicio());
        cita.setMotivoCita(request.getMotivoCita());
        cita.setNotas(limpiar(request.getNotas()));
        cita.setEsEmergencia(Boolean.TRUE.equals(request.getEsEmergencia()));
        CitaResponse creada = citaService.createCita(cita);

        Cita guardada = citaRepository.findById(creada.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + creada.getId()));
        guardada.setReservaNombreMascota(limpiar(request.getNombreMascota()));
        guardada.setReservaNombreContacto(limpiar(request.getNombreContacto()));
        guardada.setReservaTelefono(limpiar(request.getTelefono()));
        citaRepository.save(guardada);

        auditLogService.logBusiness(company.getId(), "RESERVA_RAPIDA", "Citas",
                "Reserva rápida " + guardada.getNumeroCita() + " sin paciente registrado",
                guardada.getBusinessTraceId(), "CITA", guardada.getId().toString(), null, null);

        CitaResponse respuesta = citaMapper.toResponse(guardada);
        respuesta.setRequiereAvisoManual(false);
        return respuesta;
    }

    private static String limpiar(String texto) {
        if (texto == null) return null;
        String limpio = texto.trim();
        return limpio.isEmpty() ? null : limpio;
    }
}
