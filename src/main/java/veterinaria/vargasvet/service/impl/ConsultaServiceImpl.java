package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Cita;
import veterinaria.vargasvet.domain.entity.Consulta;
import veterinaria.vargasvet.domain.entity.HistoriaClinica;
import veterinaria.vargasvet.domain.enums.EstadoCita;
import veterinaria.vargasvet.domain.enums.EstadoConsulta;
import veterinaria.vargasvet.dto.request.CerrarConsultaRequest;
import veterinaria.vargasvet.dto.request.CierreAdministrativoConsultaRequest;
import veterinaria.vargasvet.dto.request.ConsultaRequest;
import veterinaria.vargasvet.dto.response.ConsultaResponse;
import veterinaria.vargasvet.dto.response.ConsultaCierreRevisionResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.mapper.ConsultaMapper;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.ConsultaRepository;
import veterinaria.vargasvet.repository.HistoriaClinicaRepository;
import veterinaria.vargasvet.repository.MascotaRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.security.AccesoValidator;
import veterinaria.vargasvet.service.ConsultaService;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ConsultaServiceImpl implements ConsultaService {

    private final ConsultaRepository consultaRepository;
    private final HistoriaClinicaRepository historiaClinicaRepository;
    private final MascotaRepository mascotaRepository;
    private final CitaRepository citaRepository;
    private final ConsultaMapper consultaMapper;
    private final veterinaria.vargasvet.service.AuditLogService auditLogService;
    private final AccesoValidator accesoValidator;
    @org.springframework.beans.factory.annotation.Autowired
    private veterinaria.vargasvet.service.ClinicalTemplateService clinicalTemplateService;
    @org.springframework.beans.factory.annotation.Autowired
    private veterinaria.vargasvet.repository.ControlPreventivoRepository controlPreventivoRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private veterinaria.vargasvet.service.ControlPreventivoService controlPreventivoService;

    @Override
    @Transactional
    public ConsultaResponse updateConsulta(Long id, ConsultaRequest request) {
        Consulta consulta = consultaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + id));

        exigirMismaEmpresa(consulta, "No tienes permiso para modificar esta consulta");

        if (!consulta.getVersion().equals(request.getVersion())) {
            throw new IllegalArgumentException("La consulta cambió mientras editabas. Tus datos continúan en pantalla; no recargues la página y vuelve a intentar.");
        }

        boolean puedeModificarPorPermiso = accesoValidator.can("VISTA_HISTORIAS", "MODIFICAR");
        if (!SecurityUtils.isSuperAdmin() && !SecurityUtils.isAdmin()) {
            Integer currentUserId = SecurityUtils.getCurrentUserId();
            boolean esVeterinarioAsignado = consulta.getVeterinario() != null &&
                    consulta.getVeterinario().getUser() != null &&
                    consulta.getVeterinario().getUser().getId().equals(currentUserId);

            if (!esVeterinarioAsignado && !puedeModificarPorPermiso) {
                throw new IllegalArgumentException("Solo el veterinario asignado a esta consulta puede modificarla");
            }
        }

        if (consulta.getEstado() == EstadoConsulta.CERRADA) {
            throw new IllegalArgumentException("No se puede modificar una consulta cerrada");
        }

        actualizarDatosClinicos(consulta, request);

        Consulta savedConsulta = consultaRepository.saveAndFlush(consulta);
        if (clinicalTemplateService != null) {
            clinicalTemplateService.saveAnswers(savedConsulta, request.getCustomAnswers(), false);
        }

        registrarAuditoriaConsulta(savedConsulta, "ACTUALIZAR_CONSULTA",
                "Se actualizaron los datos clínicos de la consulta " + savedConsulta.getId(),
                "VERSION_" + request.getVersion(), "VERSION_" + savedConsulta.getVersion());

        return toResponseWithClinicalData(savedConsulta);
    }

    private void actualizarDatosClinicos(Consulta consulta, ConsultaRequest request) {
        if (request.getTipoConsulta() != null) consulta.setTipoConsulta(request.getTipoConsulta());
        if (request.getPesoEnConsulta() != null) {
            consulta.setPesoEnConsulta(request.getPesoEnConsulta());
            consulta.getHistoriaClinica().getMascota().setPeso(request.getPesoEnConsulta());
            mascotaRepository.save(consulta.getHistoriaClinica().getMascota());
        }
        if (request.getTemperatura() != null) consulta.setTemperatura(request.getTemperatura());
        if (request.getFrecuenciaCardiaca() != null) consulta.setFrecuenciaCardiaca(request.getFrecuenciaCardiaca());
        if (request.getFrecuenciaRespiratoria() != null) consulta.setFrecuenciaRespiratoria(request.getFrecuenciaRespiratoria());
        if (request.getMucosas() != null) consulta.setMucosas(request.getMucosas());
        if (request.getTurgenciaPiel() != null) consulta.setTurgenciaPiel(request.getTurgenciaPiel());
        if (request.getVacunacionAplicada() != null) consulta.setVacunacionAplicada(request.getVacunacionAplicada());
        if (request.getObservacionVacunacion() != null) consulta.setObservacionVacunacion(request.getObservacionVacunacion());
        if (request.getDesparasitacionAplicada() != null) consulta.setDesparasitacionAplicada(request.getDesparasitacionAplicada());
        if (request.getObservacionDesparasitacion() != null) consulta.setObservacionDesparasitacion(request.getObservacionDesparasitacion());
        if (request.getAnamnesis() != null) consulta.setAnamnesis(request.getAnamnesis());
        if (request.getExamenFisico() != null) consulta.setExamenFisico(request.getExamenFisico());
        if (request.getObservaciones() != null) consulta.setObservaciones(request.getObservaciones());
        if (request.getIndicacionesReceta() != null) consulta.setIndicacionesReceta(request.getIndicacionesReceta());
        if (consulta.getCita() != null && consulta.getCita().getMotivoCita() != null && !consulta.getCita().getMotivoCita().isBlank()) {
            consulta.setMotivoConsulta(consulta.getCita().getMotivoCita());
        }

        HistoriaClinica hc = consulta.getHistoriaClinica();
        if (request.getAntecedentesEnfermedades() != null) hc.setEnfermedades(request.getAntecedentesEnfermedades());
        if (request.getAntecedentesProcedimientos() != null) hc.setProcedimientos(request.getAntecedentesProcedimientos());
        if (request.getAntecedentesPersonales() != null) hc.setAntecedentesPersonales(request.getAntecedentesPersonales());
        if (request.getAntecedentesFamiliares() != null) hc.setAntecedentesFamiliares(request.getAntecedentesFamiliares());
        if (request.getGrupoSanguineo() != null) hc.setGrupoSanguineo(request.getGrupoSanguineo());
        historiaClinicaRepository.save(hc);
    }

    @Override
    @Transactional(readOnly = true)
    public ConsultaResponse getConsultaById(Long id) {
        Consulta consulta = consultaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada"));

        if (!SecurityUtils.isSuperAdmin()) {
            Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
            if (consulta.getHistoriaClinica().getMascota().getApoderado().getCompany() == null ||
                !consulta.getHistoriaClinica().getMascota().getApoderado().getCompany().getId().equals(currentCompanyId)) {
                throw new ResourceNotFoundException("Consulta no encontrada");
            }
        }

        return toResponseWithClinicalData(consulta);
    }

    private void exigirMismaEmpresa(Consulta consulta, String mensaje) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        var empresa = consulta.getHistoriaClinica().getMascota().getApoderado().getCompany();
        if (empresa == null || !empresa.getId().equals(SecurityUtils.getCurrentCompanyId())) {
            throw new IllegalArgumentException(mensaje);
        }
    }

    @Override
    @Transactional
    public ConsultaResponse cerrarConsulta(Long id, CerrarConsultaRequest request) {
        Consulta consulta = consultaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + id));

        exigirMismaEmpresa(consulta, "No tienes permiso para cerrar esta consulta");

        if (!consulta.getVersion().equals(request.getVersion())) {
            throw new IllegalArgumentException("La consulta cambió mientras editabas. Tus datos continúan en pantalla; no recargues la página y vuelve a intentar.");
        }

        boolean puedeCerrarPorPermiso = accesoValidator.can("VISTA_HISTORIAS", "MODIFICAR");
        if (!SecurityUtils.isSuperAdmin() && !SecurityUtils.isAdmin()) {
            Integer currentUserId = SecurityUtils.getCurrentUserId();
            boolean esVeterinarioAsignado = consulta.getVeterinario() != null &&
                    consulta.getVeterinario().getUser() != null &&
                    consulta.getVeterinario().getUser().getId().equals(currentUserId);

            if (!esVeterinarioAsignado && !puedeCerrarPorPermiso) {
                throw new IllegalArgumentException("Solo el veterinario asignado a esta consulta puede cerrarla");
            }
        }

        if (consulta.getEstado() == EstadoConsulta.CERRADA) {
            throw new IllegalArgumentException("La consulta ya se encuentra cerrada");
        }

        actualizarDatosClinicos(consulta, request);
        validarCamposObligatorios(consulta);
        if (clinicalTemplateService != null) {
            clinicalTemplateService.saveAnswers(consulta, request.getCustomAnswers(), true);
        }
        registrarAplicacionesPreventivas(id, consulta, request);

        consulta.setEstado(EstadoConsulta.CERRADA);
        consulta.setFechaCierre(veterinaria.vargasvet.util.AppClock.now());
        consulta.setCerradoPor(SecurityUtils.getCurrentUserEmail());

        Cita cita = consulta.getCita();
        if (cita != null) {
            cita.setEstado(EstadoCita.COMPLETADA);
            citaRepository.save(cita);
            liberarControlesNoAplicados(cita);
        }

        Consulta savedConsulta = consultaRepository.saveAndFlush(consulta);

        registrarAuditoriaConsulta(savedConsulta, "CERRAR_CONSULTA",
                "Se cerró la consulta " + savedConsulta.getId() + " por " + consulta.getCerradoPor(),
                EstadoConsulta.ABIERTA.name(), EstadoConsulta.CERRADA.name());

        return toResponseWithClinicalData(savedConsulta);
    }

    @Override
    @Transactional(readOnly = true)
    public ConsultaCierreRevisionResponse revisarCierre(Long id) {
        exigirAdministrador();
        Consulta consulta = consultaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + id));
        exigirMismaEmpresa(consulta, "No tienes permiso para revisar esta consulta");
        List<String> pendientes = obtenerPendientesCierre(consulta);
        return ConsultaCierreRevisionResponse.builder()
                .completa(pendientes.isEmpty())
                .pendientes(pendientes)
                .build();
    }

    @Override
    @Transactional
    public ConsultaResponse cerrarConsultaAdministrativamente(Long id, CierreAdministrativoConsultaRequest request) {
        exigirAdministrador();
        Consulta consulta = consultaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + id));
        exigirMismaEmpresa(consulta, "No tienes permiso para cerrar esta consulta");
        if (!consulta.getVersion().equals(request.getVersion())) {
            throw new IllegalArgumentException("La consulta cambió mientras revisabas. Actualiza la vista y vuelve a intentar.");
        }
        if (consulta.getEstado() == EstadoConsulta.CERRADA) {
            throw new IllegalArgumentException("La consulta ya se encuentra cerrada");
        }

        List<String> pendientes = obtenerPendientesCierre(consulta);
        consulta.setEstado(EstadoConsulta.CERRADA);
        consulta.setFechaCierre(veterinaria.vargasvet.util.AppClock.now());
        consulta.setCerradoPor(SecurityUtils.getCurrentUserEmail());
        Cita cita = consulta.getCita();
        if (cita != null) {
            cita.setEstado(EstadoCita.COMPLETADA);
            citaRepository.save(cita);
            liberarControlesNoAplicados(cita);
        }
        Consulta saved = consultaRepository.saveAndFlush(consulta);
        String detallePendientes = pendientes.isEmpty() ? "sin pendientes detectados" : String.join(", ", pendientes);
        registrarAuditoriaConsulta(saved, "CERRAR_CONSULTA_ADMINISTRATIVAMENTE",
                "Cierre excepcional por " + consulta.getCerradoPor() + ". Pendientes: " + detallePendientes,
                EstadoConsulta.ABIERTA.name(), EstadoConsulta.CERRADA.name());
        return toResponseWithClinicalData(saved);
    }

    private void exigirAdministrador() {
        if (!SecurityUtils.isAdmin() && !SecurityUtils.isSuperAdmin()) {
            throw new IllegalArgumentException("Solo un administrador puede realizar el cierre excepcional de una consulta");
        }
    }

    private static boolean textoVacio(String texto) {
        return texto == null || texto.isBlank();
    }

    private List<String> obtenerPendientesCierre(Consulta consulta) {
        List<String> pendientes = new ArrayList<>();
        if (consulta.getMotivoConsulta() == null || consulta.getMotivoConsulta().isBlank()) pendientes.add("Motivo de consulta no registrado");
        if (consulta.getTipoConsulta() == null) pendientes.add("Tipo de consulta no registrado");
        if (consulta.getPesoEnConsulta() == null) pendientes.add("Peso del paciente no registrado");
        if (consulta.getAnamnesis() == null || consulta.getAnamnesis().isBlank()) pendientes.add("Anamnesis no registrada");
        if (consulta.getVacunacionAplicada() == null) pendientes.add("No se indicó si se aplicó vacunación");
        if (consulta.getDesparasitacionAplicada() == null) pendientes.add("No se indicó si se aplicó desparasitación");
        if (Boolean.TRUE.equals(consulta.getVacunacionAplicada()) && textoVacio(consulta.getObservacionVacunacion())) {
            pendientes.add("Indique en la observación cuál fue la vacuna aplicada");
        }
        if (Boolean.TRUE.equals(consulta.getDesparasitacionAplicada()) && textoVacio(consulta.getObservacionDesparasitacion())) {
            pendientes.add("Indique en la observación cuál fue la desparasitación aplicada");
        }
        if (clinicalTemplateService != null) {
            clinicalTemplateService.missingRequiredLabels(consulta).stream()
                    .map(label -> "Campo clínico obligatorio sin completar: " + label)
                    .forEach(pendientes::add);
        }
        if (consulta.getCita() != null && controlPreventivoRepository != null) {
            controlPreventivoRepository.findByCitaSuspendeId(consulta.getCita().getId()).stream()
                    .filter(control -> control.getEstado() == veterinaria.vargasvet.domain.enums.EstadoControlPreventivo.SUSPENDIDO_POR_CITA)
                    .forEach(control -> pendientes.add("Aplicación preventiva pendiente: " + control.getNombreControl()));
        }
        return pendientes;
    }

    @Override
    @Transactional
    public ConsultaResponse reabrirConsulta(Long id) {
        Consulta consulta = consultaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + id));

        if (!SecurityUtils.isSuperAdmin() && !SecurityUtils.isAdmin()) {
            throw new IllegalArgumentException("Solo un administrador puede reabrir una historia clínica cerrada");
        }
        exigirMismaEmpresa(consulta, "No tienes permiso para reabrir esta consulta");

        if (consulta.getEstado() != EstadoConsulta.CERRADA) {
            throw new IllegalArgumentException("La consulta no se encuentra cerrada");
        }

        consulta.setEstado(EstadoConsulta.ABIERTA);

        Consulta savedConsulta = consultaRepository.saveAndFlush(consulta);

        registrarAuditoriaConsulta(savedConsulta, "REABRIR_CONSULTA",
                "Se reabrió la consulta " + savedConsulta.getId() + " por " + SecurityUtils.getCurrentUserEmail(),
                EstadoConsulta.CERRADA.name(), EstadoConsulta.ABIERTA.name());

        return toResponseWithClinicalData(savedConsulta);
    }

    private ConsultaResponse toResponseWithClinicalData(Consulta consulta) {
        ConsultaResponse response = consultaMapper.toResponse(consulta);
        if (consulta.getClinicalTemplate() != null) {
            response.setClinicalTemplateId(consulta.getClinicalTemplate().getId());
            response.setClinicalTemplateVersion(consulta.getClinicalTemplate().getVersion());
        }
        response.setCustomAnswers(clinicalTemplateService == null
                ? java.util.List.of()
                : clinicalTemplateService.answers(consulta.getId()));
        return response;
    }

    private void registrarAuditoriaConsulta(Consulta consulta, String accion, String detalle,
                                            String valorAnterior, String valorNuevo) {
        Cita cita = consulta.getCita();
        Integer companyId = resolverCompanyId(consulta);
        auditLogService.logBusiness(companyId, accion, "Consultas", detalle,
                cita != null ? cita.getBusinessTraceId() : null,
                "CONSULTA", consulta.getId().toString(), valorAnterior, valorNuevo);
    }

    /**
     * Obtiene la empresa sin asumir que todos los objetos históricos o fixtures
     * tengan cargada la relación propietario-empresa. La auditoría no debe hacer
     * fallar el cierre de una consulta por una relación opcional no inicializada.
     */
    private Integer resolverCompanyId(Consulta consulta) {
        if (consulta == null || consulta.getHistoriaClinica() == null
                || consulta.getHistoriaClinica().getMascota() == null
                || consulta.getHistoriaClinica().getMascota().getApoderado() == null
                || consulta.getHistoriaClinica().getMascota().getApoderado().getCompany() == null) {
            return SecurityUtils.getCurrentCompanyId();
        }
        return consulta.getHistoriaClinica().getMascota().getApoderado().getCompany().getId();
    }

    private void validarCamposObligatorios(Consulta consulta) {
        if (consulta.getMotivoConsulta() == null || consulta.getMotivoConsulta().isBlank()) {
            throw new IllegalArgumentException("El motivo de consulta es obligatorio para cerrar la consulta");
        }
        if (consulta.getTipoConsulta() == null) {
            throw new IllegalArgumentException("El tipo de consulta es obligatorio para cerrar la consulta");
        }
        if (consulta.getPesoEnConsulta() == null) {
            throw new IllegalArgumentException("El peso del paciente es obligatorio para cerrar la consulta");
        }
        if (consulta.getAnamnesis() == null || consulta.getAnamnesis().isBlank()) {
            throw new IllegalArgumentException("La anamnesis es obligatoria para cerrar la consulta");
        }
        if (consulta.getVacunacionAplicada() == null || consulta.getDesparasitacionAplicada() == null) {
            throw new IllegalArgumentException("Las decisiones preventivas de vacunación y desparasitación son obligatorias para cerrar la consulta");
        }
    }

    private void registrarAplicacionesPreventivas(Long consultaId, Consulta consulta, CerrarConsultaRequest request) {
        if (Boolean.TRUE.equals(consulta.getVacunacionAplicada())) {
            if (request.getRegistroVacunacion() != null) {
                if (controlPreventivoService != null) {
                    controlPreventivoService.registrarVacunacion(consultaId, request.getRegistroVacunacion());
                }
            } else if (consulta.getObservacionVacunacion() == null || consulta.getObservacionVacunacion().isBlank()) {
                throw new IllegalArgumentException("Indique en la observación cuál fue la vacuna aplicada para cerrar la consulta");
            }
        }
        if (Boolean.TRUE.equals(consulta.getDesparasitacionAplicada())) {
            if (request.getRegistroDesparasitacion() != null) {
                if (controlPreventivoService != null) {
                    controlPreventivoService.registrarDesparasitacion(consultaId, request.getRegistroDesparasitacion());
                }
            } else if (consulta.getObservacionDesparasitacion() == null || consulta.getObservacionDesparasitacion().isBlank()) {
                throw new IllegalArgumentException("Indique en la observación cuál fue la desparasitación aplicada para cerrar la consulta");
            }
        }
    }

    private void liberarControlesNoAplicados(Cita cita) {
        if (controlPreventivoRepository == null) return;
        java.time.LocalDate hoy = veterinaria.vargasvet.util.AppClock.today();
        java.util.List<veterinaria.vargasvet.domain.entity.ControlPreventivo> controles =
                controlPreventivoRepository.findByCitaSuspendeId(cita.getId());
        for (veterinaria.vargasvet.domain.entity.ControlPreventivo control : controles) {
            if (control.getEstado() != veterinaria.vargasvet.domain.enums.EstadoControlPreventivo.SUSPENDIDO_POR_CITA) continue;
            control.setCitaSuspende(null);
            control.setEstado(control.getFechaRecomendada().isBefore(hoy)
                    ? veterinaria.vargasvet.domain.enums.EstadoControlPreventivo.ATRASADO
                    : control.getFechaRecomendada().isEqual(hoy)
                    ? veterinaria.vargasvet.domain.enums.EstadoControlPreventivo.PENDIENTE
                    : !control.getFechaRecomendada().isAfter(hoy.plusDays(7))
                    ? veterinaria.vargasvet.domain.enums.EstadoControlPreventivo.PROXIMO
                    : veterinaria.vargasvet.domain.enums.EstadoControlPreventivo.PROGRAMADO);
            control.setEstadoModificadoPor(SecurityUtils.getCurrentUserEmail());
            control.setFechaModificacionEstado(veterinaria.vargasvet.util.AppClock.now());
            control.setUpdatedBy(SecurityUtils.getCurrentUserEmail());
        }
        controlPreventivoRepository.saveAll(controles);
    }
}
