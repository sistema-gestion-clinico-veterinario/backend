package veterinaria.vargasvet.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import veterinaria.vargasvet.realtime.PublicadorTiempoReal;
import veterinaria.vargasvet.domain.entity.*;
import veterinaria.vargasvet.domain.enums.*;
import veterinaria.vargasvet.dto.request.CartillaAplicacionEditRequest;
import veterinaria.vargasvet.dto.request.CartillaAplicacionRequest;
import veterinaria.vargasvet.dto.response.CartillaAplicacionResponse;
import veterinaria.vargasvet.repository.*;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.util.AppClock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartillaServiceImplTest {

    @Mock MascotaRepository mascotaRepository;
    @Mock HistoriaClinicaRepository historiaClinicaRepository;
    @Mock EmpleadoRepository empleadoRepository;
    @Mock ServiciosVeterinariosRepository serviciosRepository;
    @Mock TipoVacunaRepository tipoVacunaRepository;
    @Mock TipoDesparasitanteRepository tipoDesparasitanteRepository;
    @Mock RegistroVacunaRepository vacunaRepository;
    @Mock RegistroDesparasitacionRepository desparasitacionRepository;
    @Mock ControlPreventivoRepository controlRepository;
    @Mock CitaRepository citaRepository;
    @Mock AuditLogService auditLogService;
    @Mock PublicadorTiempoReal publicadorTiempoReal;
    @Mock veterinaria.vargasvet.service.impl.UsuarioContactoService contactoService;
    @Mock veterinaria.vargasvet.service.PetOwnershipService petOwnershipService;

    @InjectMocks CartillaServiceImpl service;

    private Company company;
    private Mascota mascota;
    private Empleado veterinario;
    private ServiciosVeterinarios servicio;
    private TipoVacuna vacuna;
    private HistoriaClinica historia;
    private ControlPreventivo pendiente;

    @BeforeEach
    void setUp() {
        company = new Company();
        company.setId(7);

        Usuario propietario = usuario(10, "Ana", "Perez");
        Apoderado apoderado = new Apoderado();
        apoderado.setUser(propietario);
        apoderado.setCompany(company);
        mascota = new Mascota();
        mascota.setId(20L);
        mascota.setNombreCompleto("Tobby");
        mascota.setEspecie(EspecieMascota.PERRO);
        mascota.setFechaNacimiento(AppClock.today().minusYears(2));
        mascota.setApoderado(apoderado);

        veterinario = new Empleado();
        veterinario.setId(30L);
        veterinario.setEstado(true);
        veterinario.setNumeroColegiatura("CMVP-1234");
        veterinario.setUser(usuario(11, "Luis", "Saavedra"));
        veterinario.setCompany(company);

        servicio = new ServiciosVeterinarios();
        servicio.setId(40L);
        servicio.setCompany(company);
        servicio.setNombre("Vacunacion");
        servicio.setTipoControlPreventivo(TipoControlServicio.VACUNACION);
        servicio.setDuracionEstimada(15);

        vacuna = new TipoVacuna();
        vacuna.setId(50L);
        vacuna.setCompany(company);
        vacuna.setEspecie(EspecieMascota.PERRO);
        vacuna.setActivo(true);
        vacuna.setNombre("Nobivac Parvo-C");
        vacuna.setPrecio(new BigDecimal("95.00"));

        historia = new HistoriaClinica();
        historia.setId(60L);
        historia.setMascota(mascota);
        historia.setNumeroHc("HC-000020");

        pendiente = new ControlPreventivo();
        pendiente.setId(70L);
        pendiente.setMascota(mascota);
        pendiente.setTipo(TipoControlPreventivo.VACUNACION);
        pendiente.setTipoVacuna(vacuna);
        pendiente.setNombreControl(vacuna.getNombre());
        pendiente.setFechaRecomendada(AppClock.today());
        pendiente.setEstado(EstadoControlPreventivo.PENDIENTE);
    }

    @Test
    @DisplayName("[CP-RF33-01] Registra vacunación separada y genera el próximo control")
    void registrarVacunacionCierraControlCreaSiguienteYCalculaPrecioEnServidor() {
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(historiaClinicaRepository.findByMascotaId(20L)).thenReturn(Optional.of(historia));
        when(controlRepository.findById(70L)).thenReturn(Optional.of(pendiente));
        when(controlRepository.existsByMascotaIdAndTipoVacunaIdAndFechaRecomendadaAndEstadoIn(
                eq(20L), eq(50L), any(), any())).thenReturn(false);
        when(controlRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(citaRepository.save(any())).thenAnswer(inv -> {
            Cita cita = inv.getArgument(0);
            cita.setId(80L);
            cita.setNumeroCita("CIT-TEST");
            return cita;
        });
        when(vacunaRepository.save(any())).thenAnswer(inv -> {
            RegistroVacuna registro = inv.getArgument(0);
            registro.setId(90L);
            return registro;
        });

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setControlPreventivoId(70L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());
        request.setIntervaloCantidad(21);
        request.setIntervaloUnidad(IntervaloUnidad.DIAS);
        request.setTotal(new BigDecimal("1.00"));
        request.setLote(" L2408A ");
        request.setDosis(new BigDecimal("1.0"));
        request.setUnidadDosis("ml");

        CartillaAplicacionResponse response;
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            response = service.registrarVacunacion(request);
        }

        assertThat(pendiente.getEstado()).isEqualTo(EstadoControlPreventivo.APLICADO);
        assertThat(response.getTotal()).isEqualByComparingTo("95.00");
        assertThat(response.getFechaProxima()).isEqualTo(AppClock.today().plusDays(21));
        assertThat(response.getLote()).isEqualTo("L2408A");

        ArgumentCaptor<RegistroVacuna> registroCaptor = ArgumentCaptor.forClass(RegistroVacuna.class);
        verify(vacunaRepository).save(registroCaptor.capture());
        assertThat(registroCaptor.getValue().getControlPreventivo()).isSameAs(pendiente);
        assertThat(registroCaptor.getValue().getIntervaloUnidad()).isEqualTo(IntervaloUnidad.DIAS);

        ArgumentCaptor<Cita> citaCaptor = ArgumentCaptor.forClass(Cita.class);
        verify(citaRepository).save(citaCaptor.capture());
        assertThat(citaCaptor.getValue().getEstado()).isEqualTo(EstadoCita.COMPLETADA);
        assertThat(citaCaptor.getValue().getTotalServicio()).isEqualByComparingTo("95.00");
        verify(publicadorTiempoReal).publicar(eq("/topic/caja/7"), any(Object.class));

        ArgumentCaptor<ControlPreventivo> controlCaptor = ArgumentCaptor.forClass(ControlPreventivo.class);
        verify(controlRepository, times(2)).save(controlCaptor.capture());
        List<ControlPreventivo> guardados = controlCaptor.getAllValues();
        assertThat(guardados).anySatisfy(control -> {
            assertThat(control.getId()).isNull();
            assertThat(control.getFechaRecomendada()).isEqualTo(AppClock.today().plusDays(21));
            assertThat(control.getEstado()).isEqualTo(EstadoControlPreventivo.PROGRAMADO);
        });
    }

    @Test
    @DisplayName("[BUG] La aplicación preventiva completa la cita iniciada sin crear otra")
    void aplicacionPreventivaCompletaLaCitaOriginal() {
        Cita citaProgramada = new Cita();
        citaProgramada.setId(81L);
        citaProgramada.setNumeroCita("CIT-PREVENTIVA");
        citaProgramada.setMascota(mascota);
        citaProgramada.setEmpleado(veterinario);
        citaProgramada.setServicio(servicio);
        citaProgramada.setEstado(EstadoCita.EN_PROCESO);
        citaProgramada.setTotalServicio(new BigDecimal("90.00"));
        pendiente.setEstado(EstadoControlPreventivo.SUSPENDIDO_POR_CITA);
        pendiente.setCitaSuspende(citaProgramada);

        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(citaRepository.findByIdForUpdate(81L)).thenReturn(Optional.of(citaProgramada));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(historiaClinicaRepository.findByMascotaId(20L)).thenReturn(Optional.of(historia));
        when(controlRepository.findById(70L)).thenReturn(Optional.of(pendiente));
        when(controlRepository.existsByMascotaIdAndTipoVacunaIdAndFechaRecomendadaAndEstadoIn(
                eq(20L), eq(50L), any(), any())).thenReturn(false);
        when(controlRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(citaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vacunaRepository.save(any())).thenAnswer(inv -> {
            RegistroVacuna registro = inv.getArgument(0);
            registro.setId(91L);
            return registro;
        });

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setCitaId(81L);
        request.setControlPreventivoId(70L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());
        request.setIntervaloCantidad(12);
        request.setIntervaloUnidad(IntervaloUnidad.MESES);

        CartillaAplicacionResponse response;
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            response = service.registrarVacunacion(request);
        }

        assertThat(citaProgramada.getEstado()).isEqualTo(EstadoCita.COMPLETADA);
        assertThat(response.getCitaId()).isEqualTo(81L);
        assertThat(response.getTotal()).isEqualByComparingTo("90.00");
        verify(citaRepository, times(1)).save(citaProgramada);
        verify(serviciosRepository, never()).findById(anyLong());
        verify(citaRepository, never()).existsOverlappingCitaVeterinarioOtraMascota(anyLong(), anyLong(), any(), any());
    }

    @Test
    @DisplayName("[BUG] Rechaza registrar sin servicioId cuando hay mas de un servicio activo del mismo tipo")
    void rechazaServicioAmbiguoSinIdExplicito() {
        ServiciosVeterinarios otroServicio = new ServiciosVeterinarios();
        otroServicio.setId(41L);
        otroServicio.setCompany(company);
        otroServicio.setNombre("Vacunacion combo");
        otroServicio.setTipoControlPreventivo(TipoControlServicio.VACUNACION);
        otroServicio.setDuracionEstimada(20);

        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findByCompanyIdAndDisponibleTrueAndActivoTrue(7))
                .thenReturn(List.of(servicio, otroServicio));

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            assertThatThrownBy(() -> service.registrarVacunacion(request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Hay mas de un servicio");
        }
        verify(citaRepository, never()).save(any());
    }

    @Test
    @DisplayName("[BUG] Rechaza el cobro cuando el profesional ya tiene otra mascota agendada en ese horario")
    void rechazaCitaCobroSiVeterinarioTieneOtraMascotaEnElHorario() {
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(citaRepository.existsOverlappingCitaVeterinarioOtraMascota(eq(30L), eq(20L), any(), any()))
                .thenReturn(true);

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            assertThatThrownBy(() -> service.registrarVacunacion(request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("otra mascota");
        }
        verify(citaRepository, never()).save(any());
        verify(vacunaRepository, never()).save(any());
    }

    @Test
    @DisplayName("[BUG] Rechaza el cobro cuando la mascota ya tiene cita con otro profesional en ese horario")
    void rechazaCitaCobroSiMascotaTieneOtroProfesionalEnElHorario() {
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(citaRepository.existsOverlappingCitaMascotaOtroVeterinario(eq(20L), eq(30L), any(), any()))
                .thenReturn(true);

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            assertThatThrownBy(() -> service.registrarVacunacion(request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("otro profesional");
        }
        verify(citaRepository, never()).save(any());
        verify(vacunaRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF33-03] Rechaza registrar dos veces la misma vacuna el mismo día sin crear cobro ni registro")
    void rechazaVacunaDuplicadaDelMismoDia() {
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(vacunaRepository.existsByHistoriaClinicaMascotaIdAndTipoVacunaIdAndFechaAplicacionAndActivoTrue(
                20L, 50L, AppClock.today())).thenReturn(true);

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());
        request.setIntervaloCantidad(21);
        request.setIntervaloUnidad(IntervaloUnidad.DIAS);

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            assertThatThrownBy(() -> service.registrarVacunacion(request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("misma fecha de aplicacion");
        }

        verify(citaRepository, never()).save(any());
        verify(vacunaRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF33-02] Registra desparasitación separada y genera el próximo control")
    void registrarDesparasitacionCierraControlYCreaSiguiente() {
        servicio.setNombre("Desparasitación");
        servicio.setTipoControlPreventivo(TipoControlServicio.DESPARASITACION);
        servicio.setPrecio(new BigDecimal("45.00"));

        TipoDesparasitante producto = new TipoDesparasitante();
        producto.setId(51L);
        producto.setCompany(company);
        producto.setEspecie(EspecieMascota.PERRO);
        producto.setActivo(true);
        producto.setNombre("Drontal Plus");
        producto.setPrecio(new BigDecimal("45.00"));

        pendiente.setTipo(TipoControlPreventivo.DESPARASITACION);
        pendiente.setTipoVacuna(null);
        pendiente.setNombreControl(producto.getNombre());

        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoDesparasitanteRepository.findById(51L)).thenReturn(Optional.of(producto));
        when(historiaClinicaRepository.findByMascotaId(20L)).thenReturn(Optional.of(historia));
        when(controlRepository.findById(70L)).thenReturn(Optional.of(pendiente));
        when(controlRepository.existsByMascotaIdAndTipoAndNombreControlIgnoreCaseAndFechaRecomendadaAndEstadoIn(
                eq(20L), eq(TipoControlPreventivo.DESPARASITACION), eq("Drontal Plus"), any(), any()))
                .thenReturn(false);
        when(controlRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(citaRepository.save(any())).thenAnswer(invocation -> {
            Cita cita = invocation.getArgument(0);
            cita.setId(81L);
            cita.setNumeroCita("CIT-DESP-TEST");
            return cita;
        });
        when(desparasitacionRepository.save(any())).thenAnswer(invocation -> {
            RegistroDesparasitacion registro = invocation.getArgument(0);
            registro.setId(91L);
            return registro;
        });

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setControlPreventivoId(70L);
        request.setServicioId(40L);
        request.setTipoDesparasitanteId(51L);
        request.setFechaAplicacion(AppClock.today());
        request.setIntervaloCantidad(3);
        request.setIntervaloUnidad(IntervaloUnidad.MESES);

        CartillaAplicacionResponse response;
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            response = service.registrarDesparasitacion(request);
        }

        assertThat(pendiente.getEstado()).isEqualTo(EstadoControlPreventivo.APLICADO);
        assertThat(response.getTipo()).isEqualTo(TipoControlPreventivo.DESPARASITACION);
        assertThat(response.getNombre()).isEqualTo("Drontal Plus");
        assertThat(response.getFechaProxima()).isEqualTo(AppClock.today().plusMonths(3));
        assertThat(response.getTotal()).isEqualByComparingTo("45.00");

        ArgumentCaptor<RegistroDesparasitacion> registroCaptor =
                ArgumentCaptor.forClass(RegistroDesparasitacion.class);
        verify(desparasitacionRepository).save(registroCaptor.capture());
        assertThat(registroCaptor.getValue().getControlPreventivo()).isSameAs(pendiente);
        assertThat(registroCaptor.getValue().getProducto()).isEqualTo("Drontal Plus");

        ArgumentCaptor<ControlPreventivo> controlCaptor = ArgumentCaptor.forClass(ControlPreventivo.class);
        verify(controlRepository, times(2)).save(controlCaptor.capture());
        assertThat(controlCaptor.getAllValues()).anySatisfy(control -> {
            assertThat(control.getId()).isNull();
            assertThat(control.getTipo()).isEqualTo(TipoControlPreventivo.DESPARASITACION);
            assertThat(control.getNombreControl()).isEqualTo("Drontal Plus");
            assertThat(control.getFechaRecomendada()).isEqualTo(AppClock.today().plusMonths(3));
        });
    }

    @Test
    @DisplayName("[CP-RF33-03] Prepara un mensaje de WhatsApp preventivo para envío manual")
    void preparaMensajePreventivoWhatsAppSinEnviarloAutomaticamente() {
        Usuario propietario = mascota.getApoderado().getUser();
        propietario.setNombre("Ana Maria");
        propietario.setApellido("Perez");
        company.setName("Patitas Felices");
        propietario.setCompany(company);
        pendiente.setFechaRecomendada(AppClock.today().plusDays(3));
        when(controlRepository.findPendientesByCompany(eq(7), any())).thenReturn(List.of(pendiente));
        when(contactoService.telefono(propietario.getId(), 7)).thenReturn("999888777");

        var resultados = service.listarRecordatoriosPreventivosWhatsApp(7);

        assertThat(resultados).singleElement().satisfies(recordatorio -> {
            assertThat(recordatorio.getControlId()).isEqualTo(70L);
            assertThat(recordatorio.getApoderadoTelefono()).isEqualTo("999888777");
            assertThat(recordatorio.getTipoControl()).isEqualTo("Vacunación");
            assertThat(recordatorio.getEstado()).isEqualTo("PROXIMO");
            assertThat(recordatorio.getMensajeWhatsApp())
                    .contains("Hola, Ana", "Patitas Felices", "Tobby", "Nobivac Parvo-C", "responde a este mensaje");
        });
    }

    @Test
    @DisplayName("Registrar sin elegir el control cierra el pendiente de la misma vacuna")
    void registrarSinControlCierraElPendienteDeLaMismaVacuna() {
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(historiaClinicaRepository.findByMascotaId(20L)).thenReturn(Optional.of(historia));
        when(controlRepository.findByMascotaIdAndTipoAndEstadoInOrderByFechaRecomendadaAsc(
                eq(20L), eq(TipoControlPreventivo.VACUNACION), any())).thenReturn(List.of(pendiente));
        when(controlRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(citaRepository.save(any())).thenAnswer(inv -> {
            Cita cita = inv.getArgument(0);
            cita.setId(80L);
            cita.setNumeroCita("CIT-TEST");
            return cita;
        });
        when(vacunaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());
        request.setIntervaloCantidad(21);
        request.setIntervaloUnidad(IntervaloUnidad.DIAS);

        conSeguridad(() -> service.registrarVacunacion(request));

        assertThat(pendiente.getEstado()).isEqualTo(EstadoControlPreventivo.APLICADO);
        ArgumentCaptor<RegistroVacuna> registro = ArgumentCaptor.forClass(RegistroVacuna.class);
        verify(vacunaRepository).save(registro.capture());
        assertThat(registro.getValue().getControlPreventivo()).isSameAs(pendiente);
    }

    @Test
    @DisplayName("Registrar sin elegir el control no cierra uno de otra vacuna ni uno lejano")
    void registrarSinControlNoCierraControlesAjenos() {
        TipoVacuna otra = new TipoVacuna();
        otra.setId(51L);
        ControlPreventivo deOtraVacuna = controlDe(71L, otra, AppClock.today().minusDays(5));
        ControlPreventivo lejano = controlDe(72L, vacuna, AppClock.today().plusDays(60));
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(empleadoRepository.findActiveByUserId(11)).thenReturn(Optional.of(veterinario));
        when(serviciosRepository.findById(40L)).thenReturn(Optional.of(servicio));
        when(tipoVacunaRepository.findById(50L)).thenReturn(Optional.of(vacuna));
        when(historiaClinicaRepository.findByMascotaId(20L)).thenReturn(Optional.of(historia));
        when(controlRepository.findByMascotaIdAndTipoAndEstadoInOrderByFechaRecomendadaAsc(
                eq(20L), eq(TipoControlPreventivo.VACUNACION), any())).thenReturn(List.of(deOtraVacuna, lejano));
        when(citaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vacunaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CartillaAplicacionRequest request = new CartillaAplicacionRequest();
        request.setMascotaId(20L);
        request.setServicioId(40L);
        request.setTipoVacunaId(50L);
        request.setFechaAplicacion(AppClock.today());
        request.setProgramarProximoControl(false);

        conSeguridad(() -> service.registrarVacunacion(request));

        assertThat(deOtraVacuna.getEstado()).isEqualTo(EstadoControlPreventivo.ATRASADO);
        assertThat(lejano.getEstado()).isEqualTo(EstadoControlPreventivo.PROGRAMADO);
    }

    @Test
    @DisplayName("Desactivar una vacunación reabre su control y cancela el siguiente")
    void desactivarVacunacionReabreElControlYCancelaElSiguiente() {
        pendiente.setFechaRecomendada(AppClock.today().minusDays(10));
        pendiente.setEstado(EstadoControlPreventivo.APLICADO);
        ControlPreventivo siguiente = controlDe(73L, vacuna, AppClock.today().plusDays(21));
        RegistroVacuna registro = registroVacuna(AppClock.today(), AppClock.today().plusDays(21));
        when(vacunaRepository.findById(90L)).thenReturn(Optional.of(registro));
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(controlRepository.findByMascotaIdAndTipoAndEstadoInOrderByFechaRecomendadaAsc(
                eq(20L), eq(TipoControlPreventivo.VACUNACION), any())).thenReturn(List.of(siguiente));
        when(controlRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        conSeguridad(() -> { service.cambiarEstadoVacunacion(90L, false); return null; });

        assertThat(registro.getActivo()).isFalse();
        assertThat(pendiente.getEstado()).isEqualTo(EstadoControlPreventivo.ATRASADO);
        assertThat(siguiente.getEstado()).isEqualTo(EstadoControlPreventivo.CANCELADO);
    }

    @Test
    @DisplayName("Reactivar una vacunación vuelve a cerrar su control y programa el siguiente")
    void reactivarVacunacionCierraElControlYProgramaElSiguiente() {
        pendiente.setFechaRecomendada(AppClock.today().minusDays(10));
        pendiente.setEstado(EstadoControlPreventivo.ATRASADO);
        RegistroVacuna registro = registroVacuna(AppClock.today(), AppClock.today().plusDays(21));
        registro.setActivo(false);
        when(vacunaRepository.findById(90L)).thenReturn(Optional.of(registro));
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(controlRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        conSeguridad(() -> { service.cambiarEstadoVacunacion(90L, true); return null; });

        assertThat(registro.getActivo()).isTrue();
        assertThat(pendiente.getEstado()).isEqualTo(EstadoControlPreventivo.APLICADO);
        ArgumentCaptor<ControlPreventivo> guardados = ArgumentCaptor.forClass(ControlPreventivo.class);
        verify(controlRepository, atLeastOnce()).save(guardados.capture());
        assertThat(guardados.getAllValues()).anySatisfy(control -> {
            assertThat(control.getId()).isNull();
            assertThat(control.getFechaRecomendada()).isEqualTo(AppClock.today().plusDays(21));
        });
    }

    @Test
    @DisplayName("Reactivar se rechaza si ya hay otra aplicación vigente igual ese día")
    void reactivarVacunacionRechazaDuplicados() {
        RegistroVacuna registro = registroVacuna(AppClock.today(), null);
        registro.setActivo(false);
        when(vacunaRepository.findById(90L)).thenReturn(Optional.of(registro));
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(vacunaRepository.existsByHistoriaClinicaMascotaIdAndTipoVacunaIdAndFechaAplicacionAndActivoTrue(
                20L, 50L, AppClock.today())).thenReturn(true);

        assertThatThrownBy(() -> conSeguridad(() -> { service.cambiarEstadoVacunacion(90L, true); return null; }))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Ya existe");
        assertThat(registro.getActivo()).isFalse();
    }

    @Test
    @DisplayName("Editar la fecha recalcula la próxima dosis y mueve el control siguiente")
    void editarLaFechaMueveElControlSiguiente() {
        LocalDate hoy = AppClock.today();
        RegistroVacuna registro = registroVacuna(hoy, hoy.plusDays(21));
        registro.setIntervaloCantidad(21);
        registro.setIntervaloUnidad(IntervaloUnidad.DIAS);
        ControlPreventivo siguiente = controlDe(73L, vacuna, hoy.plusDays(21));
        when(vacunaRepository.findById(90L)).thenReturn(Optional.of(registro));
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));
        when(controlRepository.findByMascotaIdAndTipoAndEstadoInOrderByFechaRecomendadaAsc(
                eq(20L), eq(TipoControlPreventivo.VACUNACION), any())).thenReturn(List.of(siguiente));
        when(controlRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        CartillaAplicacionEditRequest request = new CartillaAplicacionEditRequest();
        request.setFechaAplicacion(hoy.minusDays(2));

        conSeguridad(() -> service.editarVacunacion(90L, request));

        assertThat(registro.getFechaAplicacion()).isEqualTo(hoy.minusDays(2));
        assertThat(registro.getFechaProximaDosis()).isEqualTo(hoy.plusDays(19));
        assertThat(siguiente.getFechaRecomendada()).isEqualTo(hoy.plusDays(19));
    }

    @Test
    @DisplayName("Editar rechaza fecha futura, producto vencido, registro desactivado y dosis sin unidad")
    void editarValidaLosDatos() {
        LocalDate hoy = AppClock.today();
        RegistroVacuna registro = registroVacuna(hoy, null);
        when(vacunaRepository.findById(90L)).thenReturn(Optional.of(registro));
        when(mascotaRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(mascota));

        CartillaAplicacionEditRequest futura = new CartillaAplicacionEditRequest();
        futura.setFechaAplicacion(hoy.plusDays(1));
        assertThatThrownBy(() -> conSeguridad(() -> service.editarVacunacion(90L, futura)))
                .hasMessageContaining("futura");

        CartillaAplicacionEditRequest vencida = new CartillaAplicacionEditRequest();
        vencida.setFechaVencimientoProducto(hoy.minusDays(1));
        assertThatThrownBy(() -> conSeguridad(() -> service.editarVacunacion(90L, vencida)))
                .hasMessageContaining("vencido");

        CartillaAplicacionEditRequest sinUnidad = new CartillaAplicacionEditRequest();
        sinUnidad.setDosis(new BigDecimal("1.0"));
        assertThatThrownBy(() -> conSeguridad(() -> service.editarVacunacion(90L, sinUnidad)))
                .hasMessageContaining("unidad");

        registro.setActivo(false);
        assertThatThrownBy(() -> conSeguridad(() -> service.editarVacunacion(90L, new CartillaAplicacionEditRequest())))
                .hasMessageContaining("Active");
        verify(vacunaRepository, never()).save(any());
    }

    private <T> T conSeguridad(Supplier<T> accion) {
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
            security.when(SecurityUtils::getCurrentUserId).thenReturn(11);
            security.when(SecurityUtils::getCurrentUserEmail).thenReturn("vet@example.com");
            return accion.get();
        }
    }

    private ControlPreventivo controlDe(Long id, TipoVacuna tipo, LocalDate fecha) {
        ControlPreventivo control = new ControlPreventivo();
        control.setId(id);
        control.setMascota(mascota);
        control.setTipo(TipoControlPreventivo.VACUNACION);
        control.setTipoVacuna(tipo);
        control.setNombreControl("Control " + id);
        control.setFechaRecomendada(fecha);
        control.setEstado(fecha.isBefore(AppClock.today()) ? EstadoControlPreventivo.ATRASADO : EstadoControlPreventivo.PROGRAMADO);
        return control;
    }

    private RegistroVacuna registroVacuna(LocalDate aplicacion, LocalDate proxima) {
        RegistroVacuna registro = new RegistroVacuna();
        registro.setId(90L);
        registro.setHistoriaClinica(historia);
        registro.setTipoVacuna(vacuna);
        registro.setNombreVacuna(vacuna.getNombre());
        registro.setControlPreventivo(pendiente);
        registro.setFechaAplicacion(aplicacion);
        registro.setFechaProximaDosis(proxima);
        registro.setActivo(true);
        return registro;
    }

    private Usuario usuario(Integer id, String nombre, String apellido) {
        Usuario user = new Usuario();
        user.setId(id);
        user.setNombre(nombre);
        user.setApellido(apellido);
        user.setCompany(company);
        return user;
    }
}
