package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.*;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.domain.enums.EstadoCita;
import veterinaria.vargasvet.domain.enums.EstadoConsulta;
import veterinaria.vargasvet.domain.enums.TipoConsulta;
import veterinaria.vargasvet.domain.enums.TipoControlPreventivo;
import veterinaria.vargasvet.domain.enums.TipoControlServicio;
import veterinaria.vargasvet.domain.enums.EstadoControlPreventivo;
import veterinaria.vargasvet.dto.request.CitaRequest;
import veterinaria.vargasvet.dto.request.CitaReprogramacionRequest;
import veterinaria.vargasvet.dto.request.CitaReasignacionVeterinarioRequest;
import veterinaria.vargasvet.dto.response.CitaResponse;
import veterinaria.vargasvet.dto.response.AgendaCountersResponse;
import veterinaria.vargasvet.dto.response.RecordatorioWhatsAppResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.mapper.CitaMapper;
import veterinaria.vargasvet.repository.*;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.service.CitaService;
import veterinaria.vargasvet.util.BusinessValidator;

import veterinaria.vargasvet.service.EmailService;
import veterinaria.vargasvet.dto.Mail;
import veterinaria.vargasvet.dto.CitaWsEvent;
import veterinaria.vargasvet.realtime.PublicadorTiempoReal;
import java.util.Map;
import java.util.HashMap;
import java.time.format.DateTimeFormatter;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class CitaServiceImpl implements CitaService {

    private final CitaRepository citaRepository;
    private final MascotaRepository mascotaRepository;
    private final EmpleadoRepository empleadoRepository;
    private final ApoderadoRepository apoderadoRepository;
    private final ServiciosVeterinariosRepository servicioRepository;
    private final UsuarioRepository usuarioRepository;
    private final HistoriaClinicaRepository historiaClinicaRepository;
    private final ConsultaRepository consultaRepository;
    private final CompanyOperatingHourRepository companyOperatingHourRepository;
    private final CompanyExceptionRepository companyExceptionRepository;
    private final HorarioEmpleadoRepository horarioEmpleadoRepository;
    private final CitaMapper citaMapper;
    private final BusinessValidator businessValidator;
    private final AccesoValidator accesoValidator;
    private final veterinaria.vargasvet.service.AuditLogService auditLogService;
    private final EmailService emailService;
    private final PublicadorTiempoReal publicadorTiempoReal;
    private final UsuarioContactoService contactoService;
    private final veterinaria.vargasvet.service.PetOwnershipService petOwnershipService;
    private final veterinaria.vargasvet.service.OwnerContactPolicy ownerContactPolicy;
    @org.springframework.beans.factory.annotation.Autowired
    private veterinaria.vargasvet.service.ClinicalTemplateService clinicalTemplateService;
    @org.springframework.beans.factory.annotation.Autowired
    private ControlPreventivoRepository controlPreventivoRepository;

    private static final int DURACION_ESTIMADA_MINUTOS = 20;

    @Override
    @Transactional
    public CitaResponse createCita(CitaRequest request) {
        Mascota mascota = mascotaRepository.findById(request.getMascotaId())
                .orElseThrow(() -> new ResourceNotFoundException("Mascota no encontrada con ID: " + request.getMascotaId()));

        petOwnershipService.lockAuthorizers(mascota);

        if (!mascota.getActivo()) {
            throw new IllegalArgumentException("No se puede crear una cita para una mascota inactiva");
        }

        if (mascota.getApoderado() == null
                || mascota.getApoderado().getUser() == null
                || !petOwnershipService.hasActiveAuthorizer(mascota)) {
            throw new IllegalArgumentException("No se puede crear una cita porque la mascota no tiene un propietario activo");
        }

        businessValidator.checkCompanyActiva(
            mascota.getApoderado() != null && mascota.getApoderado().getUser() != null
                && mascota.getApoderado().getCompany() != null
                ? mascota.getApoderado().getCompany().getId() : null);

        // Serializa las altas de citas del mismo profesional. Sin este bloqueo, dos
        // solicitudes concurrentes pueden superar juntas la consulta de solapamiento
        // y guardar dos reservas para la misma franja.
        Empleado veterinario = empleadoRepository.findByIdForAppointmentWrite(request.getVeterinarioId())
                .orElseThrow(() -> new ResourceNotFoundException("Veterinario no encontrado con ID: " + request.getVeterinarioId()));

        if (veterinario.getUser() == null) {
            throw new IllegalArgumentException("No se puede asignar la cita a un empleado sin usuario asociado");
        }

        if (!Boolean.TRUE.equals(veterinario.getEstado())) {
            throw new IllegalArgumentException("No se puede asignar la cita a un empleado inactivo");
        }

        validarEmpleadoSegunAlcance(veterinario.getId());

        if (!SecurityUtils.isSuperAdmin()) {
            Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
            if (mascota.getApoderado().getCompany() == null || !mascota.getApoderado().getCompany().getId().equals(currentCompanyId)) {
                throw new IllegalArgumentException("No tienes permiso para crear citas para mascotas de otra clínica");
            }
            if (veterinario.getCompany() == null || !veterinario.getCompany().getId().equals(currentCompanyId)) {
                throw new IllegalArgumentException("No tienes permiso para asignar citas a veterinarios de otra clínica");
            }
        }

        ServiciosVeterinarios servicio = null;
        if (request.getServicioId() != null) {
            servicio = servicioRepository.findById(request.getServicioId())
                    .orElseThrow(() -> new ResourceNotFoundException("Servicio no encontrado con ID: " + request.getServicioId()));
            if (!Boolean.TRUE.equals(servicio.getActivo())) {
                throw new IllegalArgumentException("No se puede reservar una cita con un servicio inactivo");
            }
            if (!Boolean.TRUE.equals(servicio.getDisponible())) {
                throw new IllegalArgumentException("No se puede reservar una cita con un servicio no disponible");
            }
        }
        validarEmpleadoParaServicio(mascota, veterinario, servicio);

        boolean esEmergencia = Boolean.TRUE.equals(request.getEsEmergencia());
        validarServicioPermiteEmergencia(servicio, esEmergencia);

        int duracion = (servicio != null && servicio.getDuracionEstimada() != null)
                ? servicio.getDuracionEstimada()
                : DURACION_ESTIMADA_MINUTOS;

        LocalDateTime fechaInicio = request.getFechaHoraInicio();
        validarFechaCitaNoPasada(fechaInicio);
        LocalDateTime fechaFin = fechaInicio.plusMinutes(duracion);

        validarVentanaEmergencia(esEmergencia, fechaInicio);
        String incumplimientoHorario = incumplimientoDeHorario(veterinario, fechaInicio, fechaFin, "veterinario");
        if (!esEmergencia && incumplimientoHorario != null) {
            throw new IllegalArgumentException(incumplimientoHorario);
        }

        boolean hayCruceVeterinario = citaRepository.existsOverlappingCita(veterinario.getId(), fechaInicio, fechaFin);
        if (hayCruceVeterinario) {
            throw new IllegalArgumentException("El veterinario ya tiene una cita programada en ese horario");
        }

        boolean hayCruceMascota = !Boolean.TRUE.equals(mascota.getDatosPendientes())
                && citaRepository.existsOverlappingCitaMascota(mascota.getId(), fechaInicio, fechaFin);
        if (hayCruceMascota) {
            throw new IllegalArgumentException("La mascota ya tiene una cita programada en ese horario con otro veterinario");
        }

        Cita cita = new Cita();
        cita.setMascota(mascota);
        cita.setEmpleado(veterinario);
        cita.setFechaHoraInicio(fechaInicio);
        cita.setFechaHoraFin(fechaFin);
        cita.setDuracionMinutos(duracion);
        cita.setMotivoCita(request.getMotivoCita());
        cita.setNotas(request.getNotas());
        cita.setEstado(EstadoCita.PROGRAMADA);
        cita.setEsEmergencia(esEmergencia);
        cita.setFueraDeHorario(esEmergencia && incumplimientoHorario != null);
        
        // Atributos obligatorios en la entidad Cita
        cita.setMontoPagado(BigDecimal.ZERO);
        cita.setTotalServicio(BigDecimal.ZERO);

        if (servicio != null) {
            cita.setServicio(servicio);
            cita.setTotalServicio(servicio.getPrecio());
        }

        usuarioRepository.findById(SecurityUtils.getCurrentUserId()).ifPresent(cita::setCreadoPor);

        Cita savedCita = citaRepository.save(cita);
        vincularControlesPreventivos(savedCita, servicio, request.getControlPreventivoIds());

        auditLogService.logBusiness(getCitaCompanyId(savedCita), "CREAR_CITA", "Citas",
                "Se agendó la cita " + savedCita.getNumeroCita() + " para la mascota ID " + mascota.getId()
                        + " el " + cita.getFechaHoraInicio(),
                savedCita.getBusinessTraceId(), "CITA", savedCita.getId().toString(),
                null, EstadoCita.PROGRAMADA.name());
        if (esEmergencia) {
            auditLogService.logBusiness(getCitaCompanyId(savedCita), "CITA_EMERGENCIA", "Citas",
                    "Emergencia registrada para la cita " + savedCita.getNumeroCita()
                            + (savedCita.getFueraDeHorario() ? " fuera del horario de la clínica" : " dentro del horario de la clínica")
                            + ". Motivo: " + savedCita.getMotivoCita(),
                    savedCita.getBusinessTraceId(), "CITA", savedCita.getId().toString(),
                    null, EstadoCita.PROGRAMADA.name());
        }

        boolean confirmacionPorCorreo = enviarEmailConfirmacionCita(savedCita, mascota, veterinario, servicio, veterinario.getCompany());

        CitaResponse createdResponse = citaMapper.toResponse(savedCita);
        broadcastCitaEvent("CREAR_CITA", savedCita, createdResponse);
        if (!confirmacionPorCorreo) {
            marcarAvisoManual(createdResponse, savedCita, "confirmación");
        }
        return createdResponse;
    }

    @Override
    @Transactional
    public Long iniciarAtencion(Long id) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        if (Boolean.TRUE.equals(cita.getMascota().getDatosPendientes())) {
            throw new IllegalArgumentException("Vincula esta cita a un paciente registrado antes de iniciar la atención");
        }

        if (cita.getEstado() == EstadoCita.EN_PROCESO) {
            if (!requiereConsultaClinica(cita)) return null;
            if (cita.getConsulta() != null) {
                return cita.getConsulta().getId();
            }
            return consultaRepository.findByCitaId(id)
                    .map(Consulta::getId)
                    .orElseThrow(() -> new IllegalArgumentException("La cita está en proceso pero no se encontró la consulta asociada"));
        }

        if (cita.getEstado() != EstadoCita.PROGRAMADA &&
            cita.getEstado() != EstadoCita.REPROGRAMADA &&
            cita.getEstado() != EstadoCita.CONFIRMADA &&
            cita.getEstado() != EstadoCita.SALA_DE_ESPERA) {
            throw new IllegalArgumentException("No se puede iniciar una cita con estado: " + cita.getEstado());
        }

        if (!cita.getMascota().getActivo()) {
            throw new IllegalArgumentException("No se puede iniciar la atención porque la mascota está inactiva");
        }
        petOwnershipService.assertOperable(cita.getMascota());

        if (!SecurityUtils.isSuperAdmin() && !SecurityUtils.isAdmin()) {
            java.time.LocalDateTime ahora = veterinaria.vargasvet.util.AppClock.now();
            java.time.LocalDateTime inicioCita = cita.getFechaHoraInicio();
            long minutosRestantes = java.time.Duration.between(ahora, inicioCita).toMinutes();
            if (minutosRestantes > 60) {
                long horasRestantes = minutosRestantes / 60;
                long minutosExtra = minutosRestantes % 60;
                String tiempoRestante = horasRestantes > 0
                    ? horasRestantes + "h " + minutosExtra + "min"
                    : minutosExtra + " minutos";
                throw new IllegalArgumentException(
                    "Aún no es posible iniciar esta atención. Faltan " + tiempoRestante +
                    " para la cita. Solo se puede iniciar dentro de la hora previa al horario programado."
                );
            }
        }

        long citasEnProceso = citaRepository.countEnProcesoByEmpleadoExcluding(cita.getEmpleado().getId(), id);
        if (citasEnProceso > 0) {
            throw new IllegalArgumentException("El empleado ya tiene una atención en proceso. Debe completarla antes de iniciar otra.");
        }

        boolean esServicioNoMedico = !requiereConsultaClinica(cita);

        EstadoCita estadoAnterior = cita.getEstado();
        cita.setEstado(EstadoCita.EN_PROCESO);
        citaRepository.save(cita);

        auditLogService.logBusiness(getCitaCompanyId(cita), "INICIAR_ATENCION", "Citas",
                "Se inició la atención " + (esServicioNoMedico ? "de servicio" : "médica")
                        + " de la cita " + cita.getNumeroCita(),
                cita.getBusinessTraceId(), "CITA", cita.getId().toString(),
                estadoAnterior.name(), EstadoCita.EN_PROCESO.name());

        if (esServicioNoMedico) {
            broadcastCitaEvent("INICIAR_ATENCION", cita, citaMapper.toResponse(cita));
            return null;
        }

        HistoriaClinica hc = historiaClinicaRepository.findByMascotaId(cita.getMascota().getId())
                .orElseGet(() -> {
                    HistoriaClinica nuevaHc = new HistoriaClinica();
                    nuevaHc.setMascota(cita.getMascota());
                    nuevaHc.setNumeroHc(String.format("HC-%06d", cita.getMascota().getId()));
                    nuevaHc.setActiva(true);
                    return historiaClinicaRepository.save(nuevaHc);
                });

        Consulta consulta = new Consulta();
        consulta.setHistoriaClinica(hc);
        consulta.setCita(cita);
        consulta.setVeterinario(cita.getEmpleado());
        consulta.setFechaConsulta(veterinaria.vargasvet.util.AppClock.now());
        consulta.setMotivoConsulta(cita.getMotivoCita());
        consulta.setTipoConsulta(TipoConsulta.CONTROL_RUTINA);
        consulta.setEstado(EstadoConsulta.ABIERTA);
        if (clinicalTemplateService != null) {
            clinicalTemplateService.assignPublishedTemplate(consulta, getCitaCompanyId(cita));
        }
        
        Consulta savedConsulta = consultaRepository.save(consulta);
        broadcastCitaEvent("INICIAR_ATENCION", cita, citaMapper.toResponse(cita));
        return savedConsulta.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean requiereConsultaClinica(Long id) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));
        validarPermisoEmpresa(cita);
        return requiereConsultaClinica(cita);
    }

    @Override
    @Transactional
    public CitaResponse finalizarServicio(Long id, String notas) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));
        validarPermisoEmpresa(cita);

        if (requiereConsultaClinica(cita)) {
            throw new IllegalArgumentException("Las atenciones médicas se completan cerrando su consulta clínica");
        }
        if (cita.getServicio() != null && cita.getServicio().getTipoControlPreventivo() != null
                && cita.getServicio().getTipoControlPreventivo() != TipoControlServicio.NO_APLICA) {
            throw new IllegalArgumentException("Las vacunaciones y desparasitaciones se completan registrando la aplicación en la cartilla");
        }
        if (cita.getEstado() != EstadoCita.EN_PROCESO) {
            throw new IllegalArgumentException("Solo se puede finalizar un servicio que está en proceso");
        }
        if (notas != null && !notas.isBlank()) {
            String notasLimpias = notas.trim();
            if (notasLimpias.length() > 1000) {
                throw new IllegalArgumentException("Las observaciones no deben superar 1000 caracteres");
            }
            cita.setNotas(notasLimpias);
        }
        EstadoCita estadoAnterior = cita.getEstado();
        cita.setEstado(EstadoCita.COMPLETADA);
        Cita saved = citaRepository.save(cita);
        CitaResponse response = citaMapper.toResponse(saved);

        auditLogService.logBusiness(getCitaCompanyId(saved), "FINALIZAR_SERVICIO", "Citas",
                "Se finalizó el servicio de la cita " + saved.getNumeroCita(),
                saved.getBusinessTraceId(), "CITA", saved.getId().toString(),
                estadoAnterior.name(), EstadoCita.COMPLETADA.name());
        broadcastCitaEvent("FINALIZAR_SERVICIO", saved, response);
        return response;
    }

    private boolean requiereConsultaClinica(Cita cita) {
        if (cita.getServicio() == null) return true;
        // Las citas de vacunacion/desparasitacion NO generan ficha de consulta;
        // se atienden desde la cartilla de la mascota.
        if (cita.getServicio().getTipoControlPreventivo() != null
                && cita.getServicio().getTipoControlPreventivo() != TipoControlServicio.NO_APLICA) {
            return false;
        }
        return cita.getServicio().requiereConsultaClinica();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CitaResponse> listar(
            Integer companyId,
            LocalDate fecha,
            LocalDate fechaDesde,
            LocalDate fechaHasta,
            EstadoCita estado,
            Long veterinarioId,
            int page,
            int size) {
        if (fecha != null && (fechaDesde != null || fechaHasta != null)) {
            throw new IllegalArgumentException("Use fecha o un rango de fechas, no ambos");
        }
        if ((fechaDesde == null) != (fechaHasta == null)) {
            throw new IllegalArgumentException("Debe indicar fechaDesde y fechaHasta");
        }
        if (fechaDesde != null && fechaDesde.isAfter(fechaHasta)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final");
        }
        if (fechaDesde != null
                && java.time.temporal.ChronoUnit.DAYS.between(fechaDesde, fechaHasta) > 89) {
            throw new IllegalArgumentException("El rango de la agenda no puede superar 90 días");
        }

        Integer resolvedCompanyId = resolverCompanyId(companyId);
        LocalDate effectiveDesde = fecha != null ? fecha : fechaDesde;
        LocalDate effectiveHasta = fecha != null ? fecha : fechaHasta;
        LocalDateTime fechaInicio = effectiveDesde != null ? effectiveDesde.atStartOfDay() : null;
        LocalDateTime fechaFin = effectiveHasta != null ? effectiveHasta.plusDays(1).atStartOfDay() : null;
        Long filteredVeterinarioId = resolverFiltroEmpleado(veterinarioId);
        
        Sort sort = fechaDesde != null
                ? Sort.by(Sort.Direction.ASC, "fechaHoraInicio")
                : Sort.by(Sort.Direction.DESC, "fechaHoraInicio");
        return citaRepository.buscar(
                resolvedCompanyId, fechaInicio, fechaFin, estado, filteredVeterinarioId,
                PageRequest.of(page, size, sort))
                .map(citaMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public AgendaCountersResponse obtenerContadores(
            Integer companyId,
            LocalDate fechaDesde,
            LocalDate fechaHasta,
            Long veterinarioId) {
        if (fechaDesde != null && fechaHasta != null) {
            if (fechaDesde.isAfter(fechaHasta)) {
                throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final");
            }
            if (java.time.temporal.ChronoUnit.DAYS.between(fechaDesde, fechaHasta) > 89) {
                throw new IllegalArgumentException("El rango de la agenda no puede superar 90 días");
            }
        }

        Integer resolvedCompanyId = resolverCompanyId(companyId);
        Long filteredVeterinarioId = resolverFiltroEmpleado(veterinarioId);

        LocalDateTime fechaInicio = fechaDesde != null ? fechaDesde.atStartOfDay() : null;
        LocalDateTime fechaFin = fechaHasta != null ? fechaHasta.plusDays(1).atStartOfDay() : null;

        long programadas = 0;
        long enProceso = 0;
        long completadas = 0;
        long canceladas = 0;
        for (CitaRepository.EstadoCount fila : citaRepository.contarPorEstado(
                resolvedCompanyId,
                fechaInicio,
                fechaFin,
                filteredVeterinarioId)) {
            switch (fila.getEstado()) {
                case PROGRAMADA -> programadas = fila.getTotal();
                case EN_PROCESO -> enProceso = fila.getTotal();
                case COMPLETADA -> completadas = fila.getTotal();
                case CANCELADA -> canceladas = fila.getTotal();
                default -> {
                    // Los demás estados continúan visibles en la agenda, pero no tienen contador propio.
                }
            }
        }
        return new AgendaCountersResponse(programadas, enProceso, completadas, canceladas);
    }

    @Override
    @Transactional
    public CitaResponse cancelarCita(Long id, String motivo) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        if (cita.getEstado() == EstadoCita.COMPLETADA || cita.getEstado() == EstadoCita.CANCELADA || cita.getEstado() == EstadoCita.NO_ASISTIO) {
            throw new IllegalArgumentException("No se puede cancelar una cita que ya está " + cita.getEstado());
        }

        if (cita.getEstado() == EstadoCita.EN_PROCESO) {
            throw new IllegalArgumentException("No se puede cancelar una cita que ya está en proceso médico");
        }

        // Regla: el apoderado cancela hasta 2 horas antes; el personal puede cancelar en cualquier momento,
        // pero si falta menos de 1 hora (o la hora ya pasó) debe indicar el motivo.
        boolean desdePortal = SecurityUtils.getCurrentRolePurpose() == veterinaria.vargasvet.domain.enums.RolePurpose.CLIENT_PORTAL;
        LocalDateTime ahora = veterinaria.vargasvet.util.AppClock.now();
        if (desdePortal) {
            if (ahora.isAfter(cita.getFechaHoraInicio().minusHours(2))) {
                throw new IllegalArgumentException("No se puede cancelar la cita faltando menos de 2 horas para su inicio");
            }
        } else if (ahora.isAfter(cita.getFechaHoraInicio().minusHours(1)) && (motivo == null || motivo.isBlank())) {
            throw new IllegalArgumentException("Indica el motivo de la cancelación: la cita empieza en menos de 1 hora o ya pasó su hora");
        }

        EstadoCita estadoAnterior = cita.getEstado();
        cita.setEstado(EstadoCita.CANCELADA);
        cita.setMotivoCancelacion(motivo);
        liberarControlesPreventivos(cita);
        citaRepository.save(cita);

        broadcastCitaEvent("CANCELAR_CITA", cita, citaMapper.toResponse(cita));

        auditLogService.logBusiness(getCitaCompanyId(cita), "CANCELAR_CITA", "Citas",
                "Se canceló la cita " + cita.getNumeroCita() + ". Motivo: " + motivo,
                cita.getBusinessTraceId(), "CITA", cita.getId().toString(),
                estadoAnterior.name(), EstadoCita.CANCELADA.name());

        // Envío de correo electrónico al apoderado
        boolean avisoManualPendiente = avisarPorCorreo(cita,
                cita.getEmpleado() != null ? cita.getEmpleado().getCompany() : null,
                "Cita Cancelada", "email/cita-cancelar-template",
                Map.of("fechaCita", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").format(cita.getFechaHoraInicio()),
                        "motivo", motivo != null && !motivo.isBlank() ? motivo : "No especificado"));

        CitaResponse respuesta = citaMapper.toResponse(cita);
        if (avisoManualPendiente) {
            marcarAvisoManual(respuesta, cita, "cancelación");
        }
        return respuesta;
    }

    @Override
    @Transactional
    public CitaResponse marcarNoAsistio(Long id) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        boolean estadoValido = cita.getEstado() == EstadoCita.PROGRAMADA || cita.getEstado() == EstadoCita.PENDIENTE
                || cita.getEstado() == EstadoCita.CONFIRMADA || cita.getEstado() == EstadoCita.REPROGRAMADA;
        if (!estadoValido) {
            if (cita.getEstado() == EstadoCita.SALA_DE_ESPERA) {
                throw new IllegalArgumentException("No se puede marcar inasistencia: el paciente ya registró su llegada");
            }
            throw new IllegalArgumentException("No se puede marcar como inasistencia una cita que ya está " + cita.getEstado());
        }

        if (veterinaria.vargasvet.util.AppClock.now().isBefore(cita.getFechaHoraInicio())) {
            throw new IllegalArgumentException("No se puede marcar inasistencia antes de la hora programada de la cita");
        }

        cita.setEstado(EstadoCita.NO_ASISTIO);
        liberarControlesPreventivos(cita);
        Cita savedCita = citaRepository.save(cita);
        CitaResponse response = citaMapper.toResponse(savedCita);
        broadcastCitaEvent("NO_ASISTIO_CITA", savedCita, response);

        auditLogService.log(
            getCitaCompanyId(savedCita),
            "NO_ASISTIO_CITA",
            "Citas",
            "Se marcó como inasistencia la cita de la mascota " + cita.getMascota().getNombreCompleto()
                + " programada para el " + cita.getFechaHoraInicio()
        );

        return response;
    }

    @Override
    @Transactional
    public void eliminarCita(Long id) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        if (cita.getEstado() != EstadoCita.CANCELADA) {
            throw new IllegalArgumentException("Solo se permite eliminar citas en estado Cancelada");
        }

        cita.setEstado(EstadoCita.ELIMINADA);
        cita.setEliminadoAt(veterinaria.vargasvet.util.AppClock.now());
        
        usuarioRepository.findById(SecurityUtils.getCurrentUserId()).ifPresent(cita::setEliminadoPor);
        
        citaRepository.save(cita);
        broadcastCitaEvent("ELIMINAR_CITA", cita, citaMapper.toResponse(cita));

        auditLogService.log(
            getCitaCompanyId(cita),
            "ELIMINAR_CITA",
            "Citas",
            "Se eliminó (borrado lógico) la cita de la mascota " + cita.getMascota().getNombreCompleto() + " programada para el " + cita.getFechaHoraInicio()
        );
    }

    @Override
    @Transactional
    public CitaResponse actualizarCita(Long id, CitaRequest request) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        if (cita.getEstado() == EstadoCita.COMPLETADA || cita.getEstado() == EstadoCita.CANCELADA) {
            throw new IllegalArgumentException("No se puede modificar una cita que ya está " + cita.getEstado());
        }

        Mascota mascota = mascotaRepository.findById(request.getMascotaId())
                .orElseThrow(() -> new ResourceNotFoundException("Mascota no encontrada"));
        Long empleadoDestinoId = request.getVeterinarioId() != null ? request.getVeterinarioId() : cita.getEmpleado().getId();
        Empleado veterinario = empleadoRepository.findById(empleadoDestinoId)
                .orElseThrow(() -> new ResourceNotFoundException("Veterinario no encontrado"));

        validarEmpleadoSegunAlcance(veterinario.getId());

        if (veterinario.getUser() == null) {
            throw new IllegalArgumentException("No se puede asignar la cita a un empleado sin usuario asociado");
        }

        if (!Boolean.TRUE.equals(veterinario.getEstado())) {
            throw new IllegalArgumentException("No se puede asignar la cita a un empleado inactivo");
        }

        if (!SecurityUtils.isSuperAdmin()) {
            Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
            if (veterinario.getCompany() == null || !veterinario.getCompany().getId().equals(currentCompanyId)) {
                throw new IllegalArgumentException("No tienes permiso para asignar citas a empleados de otra clínica");
            }
        }

        if (!mascota.getId().equals(cita.getMascota().getId())) {
            petOwnershipService.lockAuthorizers(mascota);
            Integer empresaMascota = mascota.getApoderado() != null && mascota.getApoderado().getCompany() != null
                    ? mascota.getApoderado().getCompany().getId() : null;
            Integer empresaVeterinario = veterinario.getCompany() != null ? veterinario.getCompany().getId() : null;
            if (empresaMascota == null || !empresaMascota.equals(empresaVeterinario)
                    || (!SecurityUtils.isSuperAdmin() && !empresaMascota.equals(SecurityUtils.getCurrentCompanyId()))) {
                throw new IllegalArgumentException("No tienes permiso para crear citas para mascotas de otra clínica");
            }
            petOwnershipService.assertOperable(mascota);
        }

        ServiciosVeterinarios servicio = null;
        if (request.getServicioId() != null) {
            servicio = servicioRepository.findById(request.getServicioId())
                    .orElseThrow(() -> new ResourceNotFoundException("Servicio no encontrado"));
        }
        validarEmpleadoParaServicio(mascota, veterinario, servicio);

        boolean esEmergencia = Boolean.TRUE.equals(request.getEsEmergencia());
        validarServicioPermiteEmergencia(servicio, esEmergencia);

        int duracion = (servicio != null && servicio.getDuracionEstimada() != null)
                ? servicio.getDuracionEstimada()
                : DURACION_ESTIMADA_MINUTOS;

        LocalDateTime fechaInicio = request.getFechaHoraInicio();
        validarFechaCitaNoPasada(fechaInicio);
        LocalDateTime fechaFin = fechaInicio.plusMinutes(duracion);

        validarVentanaEmergencia(esEmergencia, fechaInicio);
        boolean fueraDeHorario = validarDisponibilidadCita(mascota, veterinario, fechaInicio, fechaFin, esEmergencia, id);

        cita.setMascota(mascota);
        cita.setEmpleado(veterinario);
        cita.setFechaHoraInicio(fechaInicio);
        cita.setFechaHoraFin(fechaFin);
        cita.setDuracionMinutos(duracion);
        cita.setMotivoCita(request.getMotivoCita());
        cita.setNotas(request.getNotas());
        cita.setEsEmergencia(esEmergencia);
        cita.setFueraDeHorario(fueraDeHorario);

        if (servicio != null) {
            cita.setServicio(servicio);
            cita.setTotalServicio(servicio.getPrecio());
        }

        if (request.getControlPreventivoIds() != null) {
            liberarControlesPreventivos(cita);
            vincularControlesPreventivos(cita, servicio, request.getControlPreventivoIds());
        }

        Cita updatedCita = citaRepository.save(cita);
        CitaResponse updatedResponse = citaMapper.toResponse(updatedCita);
        broadcastCitaEvent("ACTUALIZAR_CITA", updatedCita, updatedResponse);

        auditLogService.log(
            getCitaCompanyId(updatedCita),
            "ACTUALIZAR_CITA",
            "Citas",
            "Se actualizaron los datos de la cita de la mascota " + updatedCita.getMascota().getNombreCompleto() + " programada para el " + updatedCita.getFechaHoraInicio()
        );

        return updatedResponse;
    }

    @Override
    @Transactional
    public CitaResponse reprogramarCita(Long id, CitaRequest request) {
        CitaReprogramacionRequest reprogramacion = new CitaReprogramacionRequest();
        reprogramacion.setVeterinarioId(request.getVeterinarioId());
        reprogramacion.setFechaHoraInicio(request.getFechaHoraInicio());
        reprogramacion.setMotivoReprogramacion(request.getNotas());
        return reprogramarCita(id, reprogramacion);
    }

    private void vincularControlesPreventivos(Cita cita, ServiciosVeterinarios servicio, java.util.List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        if (servicio == null || servicio.getTipoControlPreventivo() == null
                || servicio.getTipoControlPreventivo() == TipoControlServicio.NO_APLICA) {
            throw new IllegalArgumentException("El servicio seleccionado no admite controles preventivos");
        }
        TipoControlPreventivo esperado = servicio.getTipoControlPreventivo() == TipoControlServicio.VACUNACION
                ? TipoControlPreventivo.VACUNACION : TipoControlPreventivo.DESPARASITACION;
        java.util.List<ControlPreventivo> controles = controlPreventivoRepository.findAllById(ids);
        if (controles.size() != new java.util.HashSet<>(ids).size()) {
            throw new IllegalArgumentException("Uno o mas controles preventivos no existen");
        }
        for (ControlPreventivo control : controles) {
            if (!control.getMascota().getId().equals(cita.getMascota().getId()) || control.getTipo() != esperado) {
                throw new IllegalArgumentException("El control preventivo no corresponde a la mascota o al servicio");
            }
            if (control.getEstado() == EstadoControlPreventivo.APLICADO
                    || control.getEstado() == EstadoControlPreventivo.CANCELADO) {
                throw new IllegalArgumentException("No se puede vincular un control preventivo cerrado");
            }
            control.setCitaSuspende(cita);
            control.setEstado(EstadoControlPreventivo.SUSPENDIDO_POR_CITA);
            control.setEstadoModificadoPor(SecurityUtils.getCurrentUserEmail());
            control.setFechaModificacionEstado(veterinaria.vargasvet.util.AppClock.now());
            control.setUpdatedBy(SecurityUtils.getCurrentUserEmail());
        }
        controlPreventivoRepository.saveAll(controles);
    }

    private void liberarControlesPreventivos(Cita cita) {
        if (controlPreventivoRepository == null) return;
        java.util.List<ControlPreventivo> controles = controlPreventivoRepository.findByCitaSuspendeId(cita.getId());
        java.time.LocalDate hoy = veterinaria.vargasvet.util.AppClock.today();
        for (ControlPreventivo control : controles) {
            control.setCitaSuspende(null);
            control.setEstado(control.getFechaRecomendada().isBefore(hoy) ? EstadoControlPreventivo.ATRASADO
                    : control.getFechaRecomendada().isEqual(hoy) ? EstadoControlPreventivo.PENDIENTE
                    : !control.getFechaRecomendada().isAfter(hoy.plusDays(7)) ? EstadoControlPreventivo.PROXIMO
                    : EstadoControlPreventivo.PROGRAMADO);
            control.setEstadoModificadoPor(SecurityUtils.getCurrentUserEmail());
            control.setFechaModificacionEstado(veterinaria.vargasvet.util.AppClock.now());
            control.setUpdatedBy(SecurityUtils.getCurrentUserEmail());
        }
        controlPreventivoRepository.saveAll(controles);
    }

    @Override
    @Transactional
    public CitaResponse reprogramarCita(Long id, CitaReprogramacionRequest request) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        // Guardar la fecha/hora original para el correo de reprogramación
        LocalDateTime originalFechaInicio = cita.getFechaHoraInicio();

        // Regla: Solo Programada o Cancelada
        if (cita.getEstado() != EstadoCita.PROGRAMADA && cita.getEstado() != EstadoCita.CANCELADA && cita.getEstado() != EstadoCita.REPROGRAMADA) {
            throw new IllegalArgumentException("Solo se pueden reprogramar citas en estado Programada, Cancelada o Reprogramada");
        }

        // Regla: 6 horas antes para apoderado, 1 hora para personal administrativo
        int hoursLimit = SecurityUtils.getCurrentRolePurpose() == veterinaria.vargasvet.domain.enums.RolePurpose.CLIENT_PORTAL ? 6 : 1;
        if (cita.getEstado() == EstadoCita.PROGRAMADA || cita.getEstado() == EstadoCita.REPROGRAMADA) {
            if (veterinaria.vargasvet.util.AppClock.now().isAfter(cita.getFechaHoraInicio().minusHours(hoursLimit))) {
                throw new IllegalArgumentException("No se puede reprogramar una cita con menos de " + hoursLimit + " horas de anticipación");
            }
        }

        Empleado veterinario = empleadoRepository.findById(request.getVeterinarioId())
                .orElseThrow(() -> new ResourceNotFoundException("Veterinario no encontrado"));

        if (!Boolean.TRUE.equals(veterinario.getEstado())) {
            throw new IllegalArgumentException("No se puede reprogramar la cita a un empleado inactivo");
        }

        validarEmpleadoSegunAlcance(veterinario.getId());
        validarEmpleadoParaServicio(cita.getMascota(), veterinario, cita.getServicio());

        LocalDateTime fechaInicio = request.getFechaHoraInicio();
        validarFechaCitaNoPasada(fechaInicio);
        LocalDateTime fechaFin = fechaInicio.plusMinutes(cita.getDuracionMinutos());

        boolean esEmergenciaCita = Boolean.TRUE.equals(cita.getEsEmergencia());
        validarVentanaEmergencia(esEmergenciaCita, fechaInicio);
        boolean fueraDeHorarioNuevo = validarDisponibilidadCita(cita.getMascota(), veterinario, fechaInicio, fechaFin, esEmergenciaCita, id);

        // Aplicar cambios
        cita.setFueraDeHorario(fueraDeHorarioNuevo);
        cita.setEmpleado(veterinario);
        cita.setFechaHoraInicio(fechaInicio);
        cita.setFechaHoraFin(fechaFin);
        cita.setEstado(EstadoCita.REPROGRAMADA);
        cita.setMotivoReprogramacion(request.getMotivoReprogramacion());
        
        // Auditoría
        cita.setReprogramadoAt(veterinaria.vargasvet.util.AppClock.now());
        usuarioRepository.findById(SecurityUtils.getCurrentUserId()).ifPresent(cita::setReprogramadoPor);

        Cita savedCita = citaRepository.save(cita);
        CitaResponse reprogramadaResponse = citaMapper.toResponse(savedCita);
        broadcastCitaEvent("REPROGRAMAR_CITA", savedCita, reprogramadaResponse);

        auditLogService.log(
            getCitaCompanyId(savedCita),
            "REPROGRAMAR_CITA",
            "Citas",
            "Se reprogramó la cita para la mascota " + cita.getMascota().getNombreCompleto() + " para la nueva fecha " + fechaInicio
        );

        // Envío de correo electrónico al apoderado
        boolean avisoManualPendiente = avisarPorCorreo(cita,
                cita.getEmpleado() != null ? cita.getEmpleado().getCompany() : null,
                "Cita Reprogramada", "email/cita-reprogramar-template",
                Map.of("fechaAnterior", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").format(originalFechaInicio),
                        "fechaNueva", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").format(fechaInicio),
                        "motivo", request.getMotivoReprogramacion() != null && !request.getMotivoReprogramacion().isBlank()
                                ? request.getMotivoReprogramacion() : "No especificado"));

        if (avisoManualPendiente) {
            marcarAvisoManual(reprogramadaResponse, savedCita, "reprogramación");
        }
        return reprogramadaResponse;
    }

    @Override
    @Transactional
    public CitaResponse reasignarVeterinario(Long id, CitaReasignacionVeterinarioRequest request) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        if (cita.getEstado() == EstadoCita.COMPLETADA || cita.getEstado() == EstadoCita.CANCELADA) {
            throw new IllegalArgumentException("No se puede modificar una cita que ya está " + cita.getEstado());
        }

        Empleado veterinarioAnterior = cita.getEmpleado();
        Empleado veterinario = empleadoRepository.findById(request.getVeterinarioId())
                .orElseThrow(() -> new ResourceNotFoundException("Veterinario no encontrado"));

        if (!Boolean.TRUE.equals(veterinario.getEstado())) {
            throw new IllegalArgumentException("No se puede asignar la cita a un empleado inactivo");
        }

        validarEmpleadoSegunAlcance(veterinario.getId());
        validarEmpleadoParaServicio(cita.getMascota(), veterinario, cita.getServicio());

        // Mantiene la misma fecha/hora - solo cambia quien atiende, no es una
        // reprogramacion. Reusa la validacion de disponibilidad para evitar choques
        // de horario del nuevo veterinario en ese mismo bloque.
        boolean fueraDeHorarioReasignado = validarDisponibilidadCita(cita.getMascota(), veterinario, cita.getFechaHoraInicio(),
                cita.getFechaHoraFin(), Boolean.TRUE.equals(cita.getEsEmergencia()), id);

        cita.setFueraDeHorario(fueraDeHorarioReasignado);
        cita.setEmpleado(veterinario);

        Cita savedCita = citaRepository.save(cita);
        CitaResponse response = citaMapper.toResponse(savedCita);
        broadcastCitaEvent("REASIGNAR_VETERINARIO_CITA", savedCita, response);

        auditLogService.log(
            getCitaCompanyId(savedCita),
            "REASIGNAR_VETERINARIO_CITA",
            "Citas",
            "Se reasignó la cita de la mascota " + cita.getMascota().getNombreCompleto() +
                " del veterinario " + (veterinarioAnterior != null ? nombreEmpleado(veterinarioAnterior) : "(sin asignar)") +
                " a " + nombreEmpleado(veterinario)
        );

        boolean avisoManualPendiente = avisarPorCorreo(cita, veterinario.getCompany(),
                "Cambio de profesional asignado", "email/cita-reasignar-veterinario-template",
                Map.of("fechaCita", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").format(cita.getFechaHoraInicio()),
                        "veterinarioNuevo", nombreEmpleado(veterinario)));

        if (avisoManualPendiente) {
            marcarAvisoManual(response, savedCita, "notificación del cambio de veterinario");
        }
        return response;
    }

    /** Marca que el paciente ya llegó a la clínica y está esperando su turno. No abre
     * la consulta (eso lo sigue haciendo iniciarAtencion) - solo registra la llegada
     * para diferenciarla de una cita que simplemente todavía no empezó su horario. */
    @Override
    @Transactional
    public CitaResponse marcarLlegada(Long id) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));

        validarPermisoEmpresa(cita);

        boolean estadoValido = cita.getEstado() == EstadoCita.PROGRAMADA || cita.getEstado() == EstadoCita.PENDIENTE
                || cita.getEstado() == EstadoCita.CONFIRMADA || cita.getEstado() == EstadoCita.REPROGRAMADA;
        if (!estadoValido) {
            throw new IllegalArgumentException("No se puede marcar la llegada de una cita con estado: " + cita.getEstado());
        }

        cita.setEstado(EstadoCita.SALA_DE_ESPERA);
        Cita savedCita = citaRepository.save(cita);
        CitaResponse response = citaMapper.toResponse(savedCita);
        broadcastCitaEvent("LLEGADA_CITA", savedCita, response);

        auditLogService.log(
            getCitaCompanyId(savedCita),
            "LLEGADA_CITA",
            "Citas",
            "Se registró la llegada de la mascota " + cita.getMascota().getNombreCompleto()
                + " para la cita programada el " + cita.getFechaHoraInicio()
        );

        return response;
    }

    private String nombreEmpleado(Empleado empleado) {
        if (empleado.getUser() == null) {
            return "ID " + empleado.getId();
        }
        return empleado.getUser().getNombre() + " " + empleado.getUser().getApellido();
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.List<CitaResponse> listarCitasVigentesPorEmpleado(Long empleadoId) {
        Empleado empleado = empleadoRepository.findById(empleadoId)
                .orElseThrow(() -> new ResourceNotFoundException("Empleado no encontrado"));
        exigirEmpleadoDeLaEmpresa(empleado);
        validarEmpleadoSegunAlcance(empleado.getId());
        return citaRepository.findCitasVigentesByEmpleadoId(empleadoId, veterinaria.vargasvet.util.AppClock.now())
                .stream().map(citaMapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.List<CitaResponse> listarCitasVigentesPorApoderado(Long apoderadoId) {
        Apoderado apoderado = apoderadoRepository.findById(apoderadoId)
                .orElseThrow(() -> new ResourceNotFoundException("Apoderado no encontrado"));
        if (!SecurityUtils.isSuperAdmin()) {
            Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
            if (apoderado.getCompany() == null || !apoderado.getCompany().getId().equals(currentCompanyId)) {
                throw new IllegalArgumentException("No tienes permiso para consultar citas de un cliente de otra empresa");
            }
        }
        return citaRepository.findCitasVigentesByApoderadoId(apoderadoId, veterinaria.vargasvet.util.AppClock.now())
                .stream().map(citaMapper::toResponse).toList();
    }

    private static final int VENTANA_EMERGENCIA_MINUTOS = 30;

    private void validarVentanaEmergencia(boolean esEmergencia, LocalDateTime fechaInicio) {
        if (esEmergencia && fechaInicio.isAfter(veterinaria.vargasvet.util.AppClock.now().plusMinutes(VENTANA_EMERGENCIA_MINUTOS))) {
            throw new IllegalArgumentException("Una emergencia solo puede registrarse para atención inmediata (dentro de los próximos "
                    + VENTANA_EMERGENCIA_MINUTOS + " minutos). Para otra fecha agenda una cita normal dentro del horario");
        }
    }

    /** Devuelve el motivo por el que el bloque queda fuera del horario de la clínica o del turno del profesional, o null si lo cubre. */
    private String incumplimientoDeHorario(Empleado empleado, LocalDateTime fechaInicio, LocalDateTime fechaFin, String sujeto) {
        Company company = empleado.getCompany();
        if (company == null) return null;
        LocalDate fechaCita = fechaInicio.toLocalDate();
        var cierre = companyExceptionRepository.findByCompanyIdAndDate(company.getId(), fechaCita);
        if (cierre.isPresent() && Boolean.FALSE.equals(cierre.get().getIsOpen())) {
            return "La clínica está cerrada el día " + fechaCita + " (" + cierre.get().getDescription() + ")";
        }
        DiaSemana diaSemana = toDiaSemana(fechaInicio.getDayOfWeek());
        var horarioClinica = companyOperatingHourRepository.findByCompanyIdAndDiaSemana(company.getId(), diaSemana);
        if (horarioClinica.isEmpty()) return "La clínica no atiende los días " + diaSemana;
        CompanyOperatingHour opHour = horarioClinica.get();
        if (Boolean.FALSE.equals(opHour.getIsOpen())) return "La clínica no abre los días " + diaSemana;
        LocalTime horaInicio = fechaInicio.toLocalTime();
        LocalTime horaFinCita = fechaFin.toLocalTime();
        if (horaInicio.isBefore(opHour.getOpeningTime()) || horaFinCita.isAfter(opHour.getClosingTime())) {
            return String.format("La cita (%s-%s) está fuera del horario de la clínica (%s-%s)",
                    horaInicio, horaFinCita, opHour.getOpeningTime(), opHour.getClosingTime());
        }
        boolean hayTurno = empleado.getHorarios() != null && empleado.getHorarios().stream()
                .filter(h -> h.getFecha() != null && h.getFecha().equals(fechaCita) && Boolean.TRUE.equals(h.getActivo()))
                .anyMatch(h -> (horaInicio.equals(h.getHoraInicio()) || horaInicio.isAfter(h.getHoraInicio()))
                        && (horaFinCita.equals(h.getHoraFin()) || horaFinCita.isBefore(h.getHoraFin())));
        if (!hayTurno) return "El " + sujeto + " no tiene turno asignado para cubrir este horario el día " + fechaCita;
        return null;
    }

    private boolean validarDisponibilidadCita(Mascota mascota, Empleado empleado, LocalDateTime fechaInicio,
                                           LocalDateTime fechaFin, boolean esEmergencia, Long citaIdExcluida) {
        String incumplimiento = incumplimientoDeHorario(empleado, fechaInicio, fechaFin, "empleado");
        if (!esEmergencia && incumplimiento != null) {
            throw new IllegalArgumentException(incumplimiento);
        }

        boolean hayCruceEmpleado = citaRepository.existsOverlappingCitaExcludeSelf(empleado.getId(), fechaInicio, fechaFin, citaIdExcluida);
        if (hayCruceEmpleado) {
            throw new IllegalArgumentException("El empleado ya tiene otra cita en ese horario");
        }

        boolean hayCruceMascota = !Boolean.TRUE.equals(mascota.getDatosPendientes())
                && citaRepository.existsOverlappingCitaMascotaExcludeSelf(mascota.getId(), fechaInicio, fechaFin, citaIdExcluida);
        if (hayCruceMascota) {
            throw new IllegalArgumentException("La mascota ya tiene otra cita programada en ese horario");
        }
        return esEmergencia && incumplimiento != null;
    }

    // TEMPORAL (periodo de pruebas): validación de fecha pasada desactivada. Revertir el cuerpo original cuando termine.
    private void validarFechaCitaNoPasada(LocalDateTime fechaInicio) {
        if (fechaInicio != null && fechaInicio.isBefore(veterinaria.vargasvet.util.AppClock.now().minusMinutes(1))) {
            throw new IllegalArgumentException("La fecha de la cita no puede ser anterior al momento actual");
        }
    }

    private void validarServicioPermiteEmergencia(ServiciosVeterinarios servicio, boolean esEmergencia) {
        if (esEmergencia && (servicio == null || !Boolean.TRUE.equals(servicio.getPermiteEmergencia()))) {
            throw new IllegalArgumentException("El servicio seleccionado no admite atención de emergencia");
        }
    }

    /** Envía el aviso a cada persona que debe recibirlo (el propietario principal y quienes tengan un vínculo vigente con
     * permiso de recibir información). Devuelve true si la clínica debe avisar por teléfono: el principal no tiene un
     * correo confirmado o, si el principal ya no es destinatario, nadie puede recibir el correo. */
    private boolean avisarPorCorreo(Cita cita, Company empresaDeRespaldo, String asunto, String plantilla,
                                    Map<String, Object> datos) {
        Mascota mascota = cita.getMascota();
        Apoderado principal = mascota.getApoderado();
        if (principal == null) return false;
        java.util.List<Apoderado> destinatarios = petOwnershipService.destinatariosDeAvisos(mascota);
        boolean principalRecibe = destinatarios.stream().anyMatch(d -> d.getId().equals(principal.getId()));
        boolean avisoManual = principalRecibe
                ? !ownerContactPolicy.puedeRecibirCorreo(principal.getUser())
                : destinatarios.stream().noneMatch(d -> ownerContactPolicy.puedeRecibirCorreo(d.getUser()));
        for (Apoderado destinatario : destinatarios) {
            if (destinatario.getUser() == null || !ownerContactPolicy.puedeRecibirCorreo(destinatario.getUser())) continue;
            try {
                Company company = principal.getCompany() != null ? principal.getCompany() : empresaDeRespaldo;
                String companyName = company != null ? company.getName() : "VargasVet";
                Map<String, Object> model = new HashMap<>(datos);
                model.put("nombreApoderado", destinatario.getUser().getNombre());
                model.put("nombreMascota", mascota.getNombreCompleto());
                model.put("companyName", companyName);
                model.put("companyLogo", company != null && company.getLogoUrl() != null ? company.getLogoUrl() : "");
                model.put("companyEmail", company != null ? company.getEmail() : "");
                model.put("companyPhone", company != null ? company.getPhone() : "");
                model.put("companyAddress", company != null ? company.getAddress() : "");
                Mail mail = emailService.createMail(destinatario.getUser().getEmail(), asunto + " - " + companyName, model);
                emailService.sendEmail(mail, plantilla);
            } catch (Exception e) {
                System.err.println("[WARNING] No se pudo enviar el aviso \"" + asunto + "\" a " + destinatario.getUser().getEmail()
                        + ": " + e.getMessage());
            }
        }
        return avisoManual;
    }

    private void exigirEmpleadoDeLaEmpresa(Empleado empleado) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (empleado.getCompany() == null || !empleado.getCompany().getId().equals(companyId)) {
            throw new ResourceNotFoundException("Empleado no encontrado");
        }
    }

    @Override
    @Transactional
    public CitaResponse vincularPaciente(Long id, Long mascotaId) {
        Cita cita = citaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cita no encontrada con ID: " + id));
        validarPermisoEmpresa(cita);

        if (!Boolean.TRUE.equals(cita.getMascota().getDatosPendientes())) {
            throw new IllegalArgumentException("Esta cita ya está vinculada a un paciente registrado");
        }
        boolean vigente = cita.getEstado() == EstadoCita.PROGRAMADA || cita.getEstado() == EstadoCita.REPROGRAMADA
                || cita.getEstado() == EstadoCita.CONFIRMADA || cita.getEstado() == EstadoCita.SALA_DE_ESPERA;
        if (!vigente) {
            throw new IllegalArgumentException("Solo se puede vincular una cita que todavía no se atendió");
        }

        Mascota destino = mascotaRepository.findById(mascotaId)
                .orElseThrow(() -> new ResourceNotFoundException("Mascota no encontrada con ID: " + mascotaId));
        Integer companyCita = cita.getMascota().getApoderado().getCompany().getId();
        if (destino.getApoderado() == null || destino.getApoderado().getCompany() == null
                || !companyCita.equals(destino.getApoderado().getCompany().getId())) {
            throw new IllegalArgumentException("La mascota debe pertenecer a la misma clínica de la cita");
        }
        if (Boolean.TRUE.equals(destino.getDatosPendientes())) {
            throw new IllegalArgumentException("Selecciona una mascota ya registrada");
        }
        petOwnershipService.assertOperable(destino);
        if (citaRepository.existsOverlappingCitaMascotaExcludeSelf(destino.getId(), cita.getFechaHoraInicio(), cita.getFechaHoraFin(), cita.getId())) {
            throw new IllegalArgumentException("La mascota ya tiene otra cita programada en ese horario");
        }

        cita.setMascota(destino);
        cita.setReservaNombreMascota(null);
        cita.setReservaNombreContacto(null);
        cita.setReservaTelefono(null);
        Cita guardada = citaRepository.save(cita);

        auditLogService.logBusiness(companyCita, "VINCULAR_PACIENTE_CITA", "Citas",
                "La cita " + guardada.getNumeroCita() + " se vinculó a la mascota ID " + destino.getId(),
                guardada.getBusinessTraceId(), "CITA", guardada.getId().toString(), null, destino.getId().toString());

        CitaResponse response = citaMapper.toResponse(guardada);
        broadcastCitaEvent("ACTUALIZAR_CITA", guardada, response);
        return response;
    }

    private void validarPermisoEmpresa(Cita cita) {
        if (!SecurityUtils.isSuperAdmin()) {
            Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
            if (cita.getMascota().getApoderado().getCompany() == null ||
                !cita.getMascota().getApoderado().getCompany().getId().equals(currentCompanyId)) {
                throw new IllegalArgumentException("No tienes permiso para realizar esta acción en esta cita");
            }
        }
        if (cita.getEmpleado() != null) {
            validarEmpleadoSegunAlcance(cita.getEmpleado().getId());
        }
    }

    private Long resolverFiltroEmpleado(Long requestedEmpleadoId) {
        if (accesoValidator.canAccessCompanyData("VISTA_CITAS_AGENDA")) return requestedEmpleadoId;
        Long ownEmpleadoId = empleadoRepository.findByUserIdAndCompanyIdAndEstadoTrue(
                        SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentCompanyId())
                .map(Empleado::getId)
                .orElse(-1L);
        if (requestedEmpleadoId != null && !requestedEmpleadoId.equals(ownEmpleadoId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "El rol activo sólo puede consultar citas propias");
        }
        return ownEmpleadoId;
    }

    private void validarEmpleadoSegunAlcance(Long empleadoId) {
        // Restringe solo a personal (STAFF); un cliente agendando desde el portal
        // no es empleado y elige libremente al veterinario, no aplica esta regla.
        if (SecurityUtils.getCurrentRoleScope() == veterinaria.vargasvet.domain.enums.RoleScope.CLIENT) return;
        if (accesoValidator.canAccessCompanyData("VISTA_CITAS_AGENDA")) return;
        Long ownEmpleadoId = empleadoRepository.findByUserIdAndCompanyIdAndEstadoTrue(
                        SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentCompanyId())
                .map(Empleado::getId)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException(
                        "El usuario no está asociado a un empleado"));
        if (!ownEmpleadoId.equals(empleadoId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "El rol activo sólo puede operar sobre citas propias");
        }
    }

    private Integer getCitaCompanyId(Cita cita) {
        if (cita.getMascota() != null && cita.getMascota().getApoderado() != null
            && cita.getMascota().getApoderado().getUser() != null
            && cita.getMascota().getApoderado().getCompany() != null) {
            return cita.getMascota().getApoderado().getCompany().getId();
        }
        return null;
    }

    private DiaSemana toDiaSemana(DayOfWeek dayOfWeek) {
        return switch (dayOfWeek) {
            case MONDAY    -> DiaSemana.LUNES;
            case TUESDAY   -> DiaSemana.MARTES;
            case WEDNESDAY -> DiaSemana.MIERCOLES;
            case THURSDAY  -> DiaSemana.JUEVES;
            case FRIDAY    -> DiaSemana.VIERNES;
            case SATURDAY  -> DiaSemana.SABADO;
            case SUNDAY    -> DiaSemana.DOMINGO;
        };
    }

    private void broadcastCitaEvent(String tipo, Cita cita, CitaResponse response) {
        Integer companyId = null;
        if (cita.getEmpleado() != null && cita.getEmpleado().getUser() != null
                && cita.getEmpleado().getCompany() != null) {
            companyId = cita.getEmpleado().getCompany().getId();
        }
        final Integer finalCompanyId = companyId;
        final CitaWsEvent event = CitaWsEvent.builder()
                .tipo(tipo)
                .cita(response)
                .companyId(finalCompanyId)
                .build();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                if (finalCompanyId != null) {
                    publicadorTiempoReal.publicar("/topic/citas/" + finalCompanyId, event);
                }
            } catch (Exception e) {
                System.err.println("WS ERROR: No se pudo transmitir evento de cita: " + e.getMessage());
            }
        });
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

    @Override
    @Transactional(readOnly = true)
    public java.util.List<String> getAdminDisponibilidad(Long empleadoId, String fecha, Long servicioId, Boolean esEmergencia, Long excludeCitaId) {
        validarEmpleadoSegunAlcance(empleadoId);
        LocalDate localDate = LocalDate.parse(fecha);

        Empleado empleado = empleadoRepository.findById(empleadoId)
                .orElseThrow(() -> new ResourceNotFoundException("Empleado no encontrado"));

        ServiciosVeterinarios servicio = servicioRepository.findById(servicioId)
                .orElseThrow(() -> new ResourceNotFoundException("Servicio no encontrado"));

        validarServicioPermiteEmergencia(servicio, Boolean.TRUE.equals(esEmergencia));

        if (empleado.getCompany() == null) {
            throw new IllegalStateException("El empleado no tiene una empresa asignada");
        }
        Integer companyId = empleado.getCompany().getId();
        int duracion = servicio.getDuracionEstimada() != null ? servicio.getDuracionEstimada() : 20;

        java.util.List<String> availableSlots = new java.util.ArrayList<>();
        java.util.List<Cita> existingAppointments = citaRepository.findActiveByEmpleadoIdAndFechaString(empleadoId, fecha);

        if (Boolean.TRUE.equals(esEmergencia)) {
            LocalTime minStart = localDate.isEqual(veterinaria.vargasvet.util.AppClock.today()) ? veterinaria.vargasvet.util.AppClock.currentTime() : LocalTime.MIN;
            LocalTime rangeStart = LocalTime.of(8, 0);
            LocalTime rangeEnd = LocalTime.of(20, 0);
            int step = Math.max(duracion, 30);

            LocalTime t = LocalTime.from(rangeStart);
            while (!t.isAfter(rangeEnd)) {
                LocalTime slotStart = t;
                LocalTime slotEnd = slotStart.plusMinutes(duracion);
                if (!slotStart.isBefore(minStart) && !slotEnd.isAfter(rangeEnd)) {
                    boolean overlap = existingAppointments.stream()
                        .filter(appt -> excludeCitaId == null || !appt.getId().equals(excludeCitaId))
                        .anyMatch(appt -> {
                            LocalTime s = appt.getFechaHoraInicio().toLocalTime();
                            LocalTime e = appt.getFechaHoraFin().toLocalTime();
                            return slotStart.isBefore(e) && slotEnd.isAfter(s);
                        });
                    if (!overlap) availableSlots.add(slotStart.toString());
                }
                t = t.plusMinutes(step);
            }
            return availableSlots;
        }

        boolean clinicClosed = companyExceptionRepository.findByCompanyIdAndDateString(companyId, fecha)
                .map(ex -> Boolean.FALSE.equals(ex.getIsOpen()))
                .orElse(false);
        if (clinicClosed) return availableSlots;

        java.time.DayOfWeek dayOfWeek = localDate.getDayOfWeek();
        DiaSemana diaSemana = switch (dayOfWeek) {
            case MONDAY    -> DiaSemana.LUNES;
            case TUESDAY   -> DiaSemana.MARTES;
            case WEDNESDAY -> DiaSemana.MIERCOLES;
            case THURSDAY  -> DiaSemana.JUEVES;
            case FRIDAY    -> DiaSemana.VIERNES;
            case SATURDAY  -> DiaSemana.SABADO;
            case SUNDAY    -> DiaSemana.DOMINGO;
        };

        var opHourOpt = companyOperatingHourRepository.findByCompanyIdAndDiaSemana(companyId, diaSemana);
        if (opHourOpt.isEmpty() || Boolean.FALSE.equals(opHourOpt.get().getIsOpen())) return availableSlots;

        LocalTime clinicOpen  = opHourOpt.get().getOpeningTime();
        LocalTime clinicClose = opHourOpt.get().getClosingTime();

        java.util.List<HorarioEmpleado> shifts = horarioEmpleadoRepository.findByEmpleadoIdAndFechaString(empleadoId, fecha);
        if (shifts.isEmpty()) return availableSlots;

        final int step = Math.max(duracion, 20);
        LocalTime minStart = localDate.isEqual(veterinaria.vargasvet.util.AppClock.today()) ? veterinaria.vargasvet.util.AppClock.currentTime() : LocalTime.MIN;

        for (HorarioEmpleado shift : shifts) {
            if (Boolean.FALSE.equals(shift.getActivo())) continue;
            LocalTime shiftStart = shift.getHoraInicio();
            LocalTime shiftEnd   = shift.getHoraFin();

            java.util.Set<LocalTime> candidates = new java.util.TreeSet<>();

            LocalTime t = shiftStart;
            while (!t.isAfter(shiftEnd)) {
                candidates.add(t);
                t = t.plusMinutes(step);
            }

            for (Cita appt : existingAppointments) {
                if (excludeCitaId != null && appt.getId().equals(excludeCitaId)) continue;
                LocalTime endTime = appt.getFechaHoraFin().toLocalTime();
                if (!endTime.isBefore(shiftStart) && !endTime.isAfter(shiftEnd)) {
                    candidates.add(endTime);
                }
            }

            for (LocalTime slotStart2 : candidates) {
                LocalTime slotEnd = slotStart2.plusMinutes(duracion);
                if (slotStart2.isBefore(minStart)) continue;
                if (slotEnd.isAfter(shiftEnd)) continue;
                if (slotStart2.isBefore(clinicOpen) || slotEnd.isAfter(clinicClose)) continue;

                boolean overlap = existingAppointments.stream()
                    .filter(appt -> excludeCitaId == null || !appt.getId().equals(excludeCitaId))
                    .anyMatch(appt -> {
                        LocalTime s = appt.getFechaHoraInicio().toLocalTime();
                        LocalTime e = appt.getFechaHoraFin().toLocalTime();
                        return slotStart2.isBefore(e) && slotEnd.isAfter(s);
                    });

                if (!overlap) availableSlots.add(slotStart2.toString());
            }
        }

        return availableSlots;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.List<CitaResponse> getServiciosNoMedicos(Long mascotaId) {
        java.util.List<Cita> servicios = citaRepository.findServiciosNoMedicosParaMascota(mascotaId);
        servicios.forEach(this::validarPermisoEmpresa);
        return servicios
                .stream().map(citaMapper::toResponse).collect(java.util.stream.Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.List<RecordatorioWhatsAppResponse> listarRecordatoriosWhatsApp(Integer companyId) {
        LocalDate hoy = veterinaria.vargasvet.util.AppClock.today();
        LocalDateTime desde = hoy.atStartOfDay();
        LocalDateTime hasta = hoy.plusDays(2).atStartOfDay();

        Long empleadoId = resolverFiltroEmpleado(null);
        return citaRepository.findCitasProximasParaRecordatorio(companyId, desde, hasta).stream()
                .filter(cita -> empleadoId == null || (cita.getEmpleado() != null
                        && empleadoId.equals(cita.getEmpleado().getId())))
                .map(cita -> construirRecordatorioWhatsApp(cita, hoy))
                .toList();
    }

    private RecordatorioWhatsAppResponse construirRecordatorioWhatsApp(Cita cita, LocalDate hoy) {
        Mascota mascota = cita.getMascota();
        var apoderado = mascota.getApoderado();
        var usuario = apoderado.getUser();
        LocalDate fechaCita = cita.getFechaHoraInicio().toLocalDate();
        long dias = java.time.temporal.ChronoUnit.DAYS.between(hoy, fechaCita);
        String servicioNombre = cita.getServicio() != null ? cita.getServicio().getNombre() : "Consulta";
        String horaCita = cita.getFechaHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
        String fechaCitaTexto = fechaCita.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String resumenDias = dias == 0 ? "Es hoy" : "En " + cantidadDias(dias);
        String estado = dias == 0 ? "HOY" : "PROXIMO";
        String nombreVeterinaria = usuario.getCompany() != null && usuario.getCompany().getName() != null
                && !usuario.getCompany().getName().isBlank()
                ? usuario.getCompany().getName().trim()
                : "la clínica veterinaria";
        String profesionalNombre = cita.getEmpleado() != null && cita.getEmpleado().getUser() != null
                ? (cita.getEmpleado().getUser().getNombre() + " "
                    + cita.getEmpleado().getUser().getApellido()).trim()
                : "nuestro equipo";
        String mensaje = construirMensajeCita(
                primerNombre(usuario.getNombre()), mascota.getNombreCompleto(), servicioNombre,
                fechaCitaTexto, horaCita, profesionalNombre, dias, nombreVeterinaria);

        return RecordatorioWhatsAppResponse.builder()
                .tipoRecordatorio("CITA")
                .citaId(cita.getId())
                .mascotaNombre(mascota.getNombreCompleto())
                .apoderadoId(apoderado.getId())
                .apoderadoNombre((usuario.getNombre() + " " + usuario.getApellido()).trim())
                .apoderadoTelefono(contactoService.telefono(usuario.getId(),
                        apoderado.getCompany() != null ? apoderado.getCompany().getId() : null))
                .tipoControl(servicioNombre)
                .nombreControl(servicioNombre)
                .fechaRecomendada(fechaCita)
                .estado(estado)
                .diasRestantes((int) dias)
                .resumenDias(resumenDias)
                .mensajeWhatsApp(mensaje)
                .build();
    }

    private String construirMensajeCita(
            String nombreCliente,
            String nombreMascota,
            String servicioNombre,
            String fechaCita,
            String horaCita,
            String profesionalNombre,
            long diasRestantes,
            String nombreVeterinaria) {
        String referenciaFecha = diasRestantes == 0
                ? "hoy"
                : diasRestantes == 1 ? "mañana" : "el " + fechaCita;

        return String.format(
                "Hola, %s 👋%n%n" +
                "Te recordamos que *%s* tiene una cita %s en *%s*.%n%n" +
                "🐾 *Mascota:* %s%n" +
                "📋 *Servicio:* %s%n" +
                "📅 *Fecha:* %s%n" +
                "🕐 *Hora:* %s%n" +
                "🩺 *Profesional:* %s%n%n" +
                "Te recomendamos llegar 10 minutos antes. Si necesitas reprogramar, responde a este mensaje con anticipación.",
                nombreCliente, nombreMascota, referenciaFecha, nombreVeterinaria,
                nombreMascota, servicioNombre, fechaCita, horaCita, profesionalNombre);
    }

    private static String primerNombre(String nombreCompleto) {
        if (nombreCompleto == null || nombreCompleto.isBlank()) return "estimado cliente";
        return nombreCompleto.trim().split("\\s+")[0];
    }

    private static String cantidadDias(long dias) {
        return dias + (dias == 1 ? " día" : " días");
    }

    /** @return false si el propietario no tiene un correo verificado y hay que avisarle por otro medio. */
    private boolean enviarEmailConfirmacionCita(Cita cita, Mascota mascota, Empleado veterinario,
                                                ServiciosVeterinarios servicio, Company company) {
        boolean avisoManual = false;
        try {
            var apoderado = mascota.getApoderado();
            java.util.List<Apoderado> destinatarios = petOwnershipService.destinatariosDeAvisos(mascota);
            boolean principalRecibe = destinatarios.stream().anyMatch(d -> d.getId().equals(apoderado.getId()));
            avisoManual = principalRecibe
                    ? !ownerContactPolicy.puedeRecibirCorreo(apoderado.getUser())
                    : destinatarios.stream().noneMatch(d -> ownerContactPolicy.puedeRecibirCorreo(d.getUser()));
            java.util.List<Apoderado> alcanzables = destinatarios.stream()
                    .filter(d -> ownerContactPolicy.puedeRecibirCorreo(d.getUser())).toList();
            if (alcanzables.isEmpty()) {
                log.warn("No se envía email de confirmación: ninguna persona con vínculo vigente con la mascota {} tiene el correo verificado",
                        mascota.getId());
                return false;
            }

            String nombreMascota = mascota.getNombreCompleto();
            String nombreVeterinario = veterinario.getUser() != null
                    ? (veterinario.getUser().getNombre() + " " + veterinario.getUser().getApellido()).trim()
                    : "Por asignar";
            String servicioNombre = servicio != null ? servicio.getNombre() : "Consulta general";

            DateTimeFormatter fmtFecha = DateTimeFormatter.ofPattern("dd 'de' MMMM 'de' yyyy", java.util.Locale.forLanguageTag("es"));
            DateTimeFormatter fmtHora = DateTimeFormatter.ofPattern("HH:mm");
            String fechaCita = cita.getFechaHoraInicio().format(fmtFecha);
            String horaCita = cita.getFechaHoraInicio().format(fmtHora);

            String companyName = company != null ? company.getName() : "Veterinaria";
            String companyEmail = company != null && company.getEmail() != null ? company.getEmail() : "";
            String companyPhone = company != null && company.getPhone() != null ? company.getPhone() : "";
            String companyAddress = company != null && company.getAddress() != null ? company.getAddress() : "";
            String companyLogo = company != null && company.getLogoUrl() != null ? company.getLogoUrl() : null;

            for (Apoderado destinatario : alcanzables) {
            var user = destinatario.getUser();
            String nombreApoderado = (user.getNombre() + " " + user.getApellido()).trim();
            Map<String, Object> model = new HashMap<>();
            model.put("nombreApoderado", nombreApoderado);
            model.put("nombreMascota", nombreMascota);
            model.put("nombreVeterinario", nombreVeterinario);
            model.put("servicioNombre", servicioNombre);
            model.put("fechaCita", fechaCita);
            model.put("horaCita", horaCita);
            model.put("companyName", companyName);
            model.put("companyEmail", companyEmail);
            model.put("companyPhone", companyPhone);
            model.put("companyAddress", companyAddress);
            model.put("companyLogo", companyLogo);

            Mail mail = emailService.createMail(
                    user.getEmail(),
                    "Cita confirmada - " + nombreMascota + " - " + companyName,
                    model
            );
            emailService.sendEmail(mail, "cita-confirmar-template");
            log.info("Email de confirmación de cita enviado a {} para cita #{}", user.getEmail(), cita.getNumeroCita());
            }
        } catch (Exception e) {
            log.error("Error al enviar email de confirmación de cita {}: {}", cita.getNumeroCita(), e.getMessage());
        }
        return !avisoManual;
    }

    private void marcarAvisoManual(CitaResponse response, Cita cita, String aviso) {
        response.setRequiereAvisoManual(true);
        response.setTelefonoAviso(ownerContactPolicy.telefono(cita.getMascota().getApoderado()));
        auditLogService.log(
                getCitaCompanyId(cita),
                "AVISO_CITA_MANUAL",
                "Citas",
                "No se envió por correo la " + aviso + " de la cita de la mascota " + cita.getMascota().getNombreCompleto()
                        + " porque el cliente no tiene un correo verificado; se indicó avisarle por teléfono");
    }

    private void validarEmpleadoParaServicio(Mascota mascota, Empleado empleado,
                                              ServiciosVeterinarios servicio) {
        Integer companyId = mascota.getApoderado() != null && mascota.getApoderado().getCompany() != null
                ? mascota.getApoderado().getCompany().getId()
                : null;
        Integer employeeCompanyId = empleado.getCompany() != null ? empleado.getCompany().getId() : null;
        if (companyId == null || !companyId.equals(employeeCompanyId)) {
            throw new IllegalArgumentException(
                    "La mascota y el profesional deben pertenecer a la misma clínica");
        }
        if (servicio == null) {
            return;
        }
        Integer serviceCompanyId = servicio.getCompany() != null ? servicio.getCompany().getId() : null;
        if (!companyId.equals(serviceCompanyId)) {
            throw new ResourceNotFoundException("Servicio no encontrado");
        }
        if (servicio.getTipoEmpleado() == null) {
            return;
        }
        Long requiredTypeId = servicio.getTipoEmpleado().getId();
        boolean employeeHasRequiredType = empleado.getTiposEmpleado().stream()
                .anyMatch(tipo -> requiredTypeId.equals(tipo.getId()));
        if (!employeeHasRequiredType) {
            throw new IllegalArgumentException(
                    "El empleado seleccionado no tiene un tipo habilitado para este servicio");
        }
        if (servicio.getEspecialidadRequerida() != null) {
            Long requiredSpecialtyId = servicio.getEspecialidadRequerida().getId();
            boolean employeeHasRequiredSpecialty = empleado.getEspecialidades().stream()
                    .anyMatch(especialidad -> requiredSpecialtyId.equals(especialidad.getId()));
            if (!employeeHasRequiredSpecialty) {
                throw new IllegalArgumentException(
                        "El empleado seleccionado no tiene la especialidad requerida por este servicio");
            }
        }
    }
}
