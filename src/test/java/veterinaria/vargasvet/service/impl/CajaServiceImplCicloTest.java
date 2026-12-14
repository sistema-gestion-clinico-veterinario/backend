package veterinaria.vargasvet.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.SesionCaja;
import veterinaria.vargasvet.domain.enums.EstadoSesionCaja;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.dto.request.AperturaCajaRequest;
import veterinaria.vargasvet.dto.request.ArqueoCajaRequest;
import veterinaria.vargasvet.dto.request.MovimientoEgresoRequest;
import veterinaria.vargasvet.dto.request.ReferenciaPago;
import veterinaria.vargasvet.dto.response.SesionCajaResponse;
import veterinaria.vargasvet.repository.CajaRepository;
import veterinaria.vargasvet.repository.CitaRepository;
import veterinaria.vargasvet.repository.MovimientoCajaRepository;
import veterinaria.vargasvet.repository.PurchaseRepository;
import veterinaria.vargasvet.repository.SesionCajaRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.PuntoCobroService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CajaServiceImplCicloTest {

    @Mock MovimientoCajaRepository movimientoRepo;
    @Mock CitaRepository citaRepository;
    @Mock PurchaseRepository purchaseRepository;
    @Mock SesionCajaRepository sesionCajaRepository;
    @Mock AuditLogService auditLogService;
    @Mock UsuarioRepository usuarioRepository;
    @Mock PuntoCobroService puntoCobroService;
    @Mock CajaRepository cajaRepository;
    @Mock veterinaria.vargasvet.service.ControlDeTurnoDeCaja controlDeTurno;

    private CajaServiceImpl service;

    private void loguear(RolePurpose proposito) {
        UsuarioPrincipal principal = new UsuarioPrincipal(10, "ana@example.test", "", List.of(), 7,
                2, RoleScope.STAFF, proposito, 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @BeforeEach
    void setUp() {
        service = new CajaServiceImpl(movimientoRepo, citaRepository, purchaseRepository, sesionCajaRepository,
                auditLogService, usuarioRepository, puntoCobroService, cajaRepository,
                controlDeTurno);
        loguear(RolePurpose.COMPANY_ADMIN);
        Caja caja = new Caja();
        caja.setId(3L);
        caja.setCompanyId(7);
        caja.setNombre("Caja 1");
        lenient().when(puntoCobroService.resolverParaOperar(7)).thenReturn(caja);
        lenient().when(sesionCajaRepository.save(any(SesionCaja.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(sesionCajaRepository.saveAndFlush(any(SesionCaja.class))).thenAnswer(i -> {
            SesionCaja s = i.getArgument(0);
            s.setId(55L);
            return s;
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private AperturaCajaRequest apertura(String monto) {
        AperturaCajaRequest r = new AperturaCajaRequest();
        r.setCompanyId(7);
        r.setMontoApertura(new BigDecimal(monto));
        return r;
    }

    private ArqueoCajaRequest arqueo(String contado, String observaciones, Long sesionId) {
        ArqueoCajaRequest r = new ArqueoCajaRequest();
        r.setCompanyId(7);
        r.setEfectivoContado(new BigDecimal(contado));
        r.setObservaciones(observaciones);
        r.setSesionId(sesionId);
        return r;
    }

    private SesionCaja abierta(String apertura) {
        SesionCaja s = new SesionCaja();
        s.setId(55L);
        s.setCompanyId(7);
        s.setCajaId(3L);
        s.setEstado(EstadoSesionCaja.ABIERTA);
        s.setMontoApertura(new BigDecimal(apertura));
        s.setEfectivoEsperado(new BigDecimal(apertura));
        s.setAbiertaPorUsuarioId(10);
        return s;
    }

    private void efectivo(String ingresos, String egresos, String devoluciones) {
        when(movimientoRepo.sumBySesionAndTipoAndMetodo(55L, TipoMovimiento.INGRESO, MetodoPago.EFECTIVO)).thenReturn(new BigDecimal(ingresos));
        when(movimientoRepo.sumBySesionAndTipoAndMetodo(55L, TipoMovimiento.EGRESO, MetodoPago.EFECTIVO)).thenReturn(new BigDecimal(egresos));
        when(movimientoRepo.sumBySesionAndTipoAndMetodo(55L, TipoMovimiento.DEVOLUCION, MetodoPago.EFECTIVO)).thenReturn(new BigDecimal(devoluciones));
    }

    private void caja3Abierta(SesionCaja s) {
        when(sesionCajaRepository.bloquearPorCajaYEstado(3L, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.of(s));
    }

    @Test
    void abrirCreaSesionAbiertaConMontoYAuditoria() {
        when(sesionCajaRepository.findFirstByCajaIdAndEstado(3L, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.empty());
        when(sesionCajaRepository.findFirstByAbiertaPorUsuarioIdAndEstado(10, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.empty());

        SesionCajaResponse r = service.abrirCaja(apertura("100.00"));

        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.ABIERTA);
        assertThat(r.getMontoApertura()).isEqualByComparingTo("100.00");
        assertThat(r.getEfectivoEsperado()).isEqualByComparingTo("100.00");
        verify(auditLogService).log(eq(7), eq("ABRIR_CAJA"), eq("Caja"), any());
    }

    @Test
    void abrirDosVecesLaMismaCajaSeRechaza() {
        when(sesionCajaRepository.findFirstByCajaIdAndEstado(3L, EstadoSesionCaja.ABIERTA))
                .thenReturn(Optional.of(abierta("100")));
        assertThatThrownBy(() -> service.abrirCaja(apertura("50")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ya se encuentra abierta");
        verify(sesionCajaRepository, never()).saveAndFlush(any());
    }

    @Test
    void abrirConOtraCajaAbiertaDeLaMismaPersonaSeRechaza() {
        when(sesionCajaRepository.findFirstByCajaIdAndEstado(3L, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.empty());
        when(sesionCajaRepository.findFirstByAbiertaPorUsuarioIdAndEstado(10, EstadoSesionCaja.ABIERTA))
                .thenReturn(Optional.of(abierta("20")));
        assertThatThrownBy(() -> service.abrirCaja(apertura("50")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Ya tienes una caja abierta");
    }

    @Test
    void cerrarCalculaEsperadoSoloConEfectivoYDiferencia() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("80.00", "30.00", "10.00");

        SesionCajaResponse r = service.cerrarCaja(arqueo("135.00", "Faltaron 5 soles de vuelto", null));

        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.CERRADA);
        assertThat(r.getEfectivoEsperado()).isEqualByComparingTo("140.00");
        assertThat(r.getDiferencia()).isEqualByComparingTo("-5.00");
        assertThat(s.getCerradaAt()).isNotNull();
        assertThat(s.getCerradaPorUsuarioId()).isEqualTo(10);
        verify(auditLogService).log(eq(7), eq("CERRAR_CAJA"), eq("Caja"), any());
    }

    @Test
    void cerrarConDiferenciaSinObservacionesSeRechazaYNoCierra() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");

        assertThatThrownBy(() -> service.cerrarCaja(arqueo("90.00", "   ", null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Explica la diferencia");
        assertThat(s.getEstado()).isEqualTo(EstadoSesionCaja.ABIERTA);
        verify(sesionCajaRepository, never()).save(any());
        verify(auditLogService, never()).log(any(), any(), any(), any());
    }

    @Test
    void cerrarSinDiferenciaNoExigeObservaciones() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");

        SesionCajaResponse r = service.cerrarCaja(arqueo("100.00", null, null));

        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.CERRADA);
        assertThat(r.getDiferencia()).isEqualByComparingTo("0");
    }

    @Test
    void cerrarSinCajaAbiertaSeRechaza() {
        when(sesionCajaRepository.bloquearPorCajaYEstado(3L, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.cerrarCaja(arqueo("10", null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Debe abrir la caja");
    }

    @Test
    void cerrarSesionYaCerradaPorIdSeRechaza() {
        SesionCaja s = abierta("10");
        s.setEstado(EstadoSesionCaja.CERRADA);
        when(sesionCajaRepository.bloquearPorIdYCompany(55L, 7)).thenReturn(Optional.of(s));
        assertThatThrownBy(() -> service.cerrarCaja(arqueo("10", null, 55L)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ya no está abierta");
    }

    @Test
    void noAdminNoPuedeCerrarCajaAjena() {
        loguear(RolePurpose.CUSTOM);
        assertThatThrownBy(() -> service.cerrarCaja(arqueo("10", null, 55L)))
                .isInstanceOf(AccessDeniedException.class);
        verify(sesionCajaRepository, never()).bloquearPorIdYCompany(anyLong(), any());
    }

    @Test
    void adminCierraCajaAjenaPorId() {
        SesionCaja s = abierta("10");
        s.setAbiertaPorUsuarioId(99);
        when(sesionCajaRepository.bloquearPorIdYCompany(55L, 7)).thenReturn(Optional.of(s));
        efectivo("0", "0", "0");

        SesionCajaResponse r = service.cerrarCaja(arqueo("10", null, 55L));

        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.CERRADA);
        assertThat(s.getCerradaPorUsuarioId()).isEqualTo(10);
    }

    @Test
    void otraSedeSeRechaza() {
        AperturaCajaRequest r = apertura("10");
        r.setCompanyId(8);
        assertThatThrownBy(() -> service.abrirCaja(r)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("otra sede");
    }

    @Test
    void arquearNoCierraYDejaRegistroEnAuditoria() {
        SesionCaja s = abierta("100");
        caja3Abierta(s);
        efectivo("0", "0", "0");

        SesionCajaResponse r = service.arquearCaja(arqueo("90", null, null));

        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.ABIERTA);
        assertThat(r.getDiferencia()).isEqualByComparingTo("-10");
        verify(auditLogService).log(eq(7), eq("ARQUEO_CAJA"), eq("Caja"), any());
    }

    private MovimientoCajaRepository.TotalDigitalDeSesion fila(MetodoPago metodo, TipoMovimiento tipo, String total) {
        return new MovimientoCajaRepository.TotalDigitalDeSesion() {
            public Long getSesionId() { return 55L; }
            public MetodoPago getMetodoPago() { return metodo; }
            public TipoMovimiento getTipo() { return tipo; }
            public BigDecimal getTotal() { return new BigDecimal(total); }
        };
    }

    private void digitales(MovimientoCajaRepository.TotalDigitalDeSesion... filas) {
        when(movimientoRepo.totalesPorMetodoDeLasSesiones(eq(List.of(55L)), any())).thenReturn(List.of(filas));
    }

    private ArqueoCajaRequest arqueoDigital(String contado, String observaciones, MetodoPago metodo, String declarado) {
        ArqueoCajaRequest r = arqueo(contado, observaciones, null);
        r.setMontosDigitales(new java.util.EnumMap<>(MetodoPago.class));
        r.getMontosDigitales().put(metodo, new BigDecimal(declarado));
        return r;
    }

    @Test
    void elEsperadoDigitalEsIngresoMenosDevolucionYNoTocaElEfectivo() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");
        digitales(fila(MetodoPago.YAPE, TipoMovimiento.INGRESO, "80.00"),
                fila(MetodoPago.YAPE, TipoMovimiento.DEVOLUCION, "30.00"));

        SesionCajaResponse r = service.arquearCaja(arqueoDigital("100.00", null, MetodoPago.YAPE, "50.00"));

        assertThat(r.getEfectivoEsperado()).isEqualByComparingTo("100.00");
        assertThat(r.getMetodos()).hasSize(1);
        assertThat(r.getMetodos().get(0).getMetodoPago()).isEqualTo(MetodoPago.YAPE);
        assertThat(r.getMetodos().get(0).getEsperado()).isEqualByComparingTo("50.00");
        assertThat(r.getMetodos().get(0).getDiferencia()).isEqualByComparingTo("0");
        assertThat(s.getYapeDeclarado()).isEqualByComparingTo("50.00");
    }

    @Test
    void cerrarExigeDeclararCadaMetodoDigitalConMovimientos() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");
        digitales(fila(MetodoPago.PLIN, TipoMovimiento.INGRESO, "45.00"));

        assertThatThrownBy(() -> service.cerrarCaja(arqueo("100.00", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Indica cuánto muestra Plin").hasMessageContaining("45.00");
        assertThat(s.getEstado()).isEqualTo(EstadoSesionCaja.ABIERTA);
        verify(sesionCajaRepository, never()).save(any());
    }

    @Test
    void cerrarConDiferenciaDigitalSinObservacionesSeRechaza() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");
        digitales(fila(MetodoPago.TARJETA, TipoMovimiento.INGRESO, "200.00"));

        assertThatThrownBy(() -> service.cerrarCaja(arqueoDigital("100.00", " ", MetodoPago.TARJETA, "190.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tarjeta").hasMessageContaining("Explica la diferencia");
        assertThat(s.getEstado()).isEqualTo(EstadoSesionCaja.ABIERTA);
    }

    @Test
    void cerrarConDiferenciaDigitalExplicadaGuardaLoDeclaradoYLaDiferencia() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");
        digitales(fila(MetodoPago.TARJETA, TipoMovimiento.INGRESO, "200.00"));

        SesionCajaResponse r = service.cerrarCaja(
                arqueoDigital("100.00", "El POS descontó una anulación", MetodoPago.TARJETA, "190.00"));

        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.CERRADA);
        assertThat(s.getTarjetaDeclarado()).isEqualByComparingTo("190.00");
        assertThat(r.getMetodos().get(0).getDiferencia()).isEqualByComparingTo("-10.00");
    }

    @Test
    void sinMovimientosDigitalesNoSeExigeDeclararNada() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");

        SesionCajaResponse r = service.cerrarCaja(arqueo("100.00", null, null));

        assertThat(r.getMetodos()).isEmpty();
        assertThat(s.getYapeDeclarado()).isNull();
    }

    @Test
    void noSeAceptaDeclararEfectivoComoMetodoDigital() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);
        efectivo("0", "0", "0");

        assertThatThrownBy(() -> service.arquearCaja(arqueoDigital("100.00", null, MetodoPago.EFECTIVO, "10.00")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Yape, Plin o tarjeta");
    }

    @Test
    void registrarUnMovimientoBloqueaLaSesionYSeRechazaSiLaCajaYaSeCerro() {
        when(sesionCajaRepository.bloquearPorCajaYEstado(3L, EstadoSesionCaja.ABIERTA)).thenReturn(Optional.empty());
        MovimientoEgresoRequest egreso = new MovimientoEgresoRequest();
        egreso.setCompanyId(7);
        egreso.setMonto(new BigDecimal("5.00"));

        assertThatThrownBy(() -> service.registrarEgreso(egreso))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Debe abrir la caja");
        verify(movimientoRepo, never()).save(any());
        verify(sesionCajaRepository, never()).findFirstByCajaIdAndEstado(anyLong(), any());
    }

    @Test
    void elIngresoGuardaElVinculoConLaVentaParaPoderVerSuComprobante() {
        SesionCaja s = abierta("100.00");
        caja3Abierta(s);

        service.registrarIngresoPorVentaLibre(7, new BigDecimal("25.00"), MetodoPago.EFECTIVO, "Venta VL-20261206-ABC123 - Cliente de mostrador", 77L,
                ReferenciaPago.NINGUNA);

        var captor = org.mockito.ArgumentCaptor.forClass(veterinaria.vargasvet.domain.entity.MovimientoCaja.class);
        verify(movimientoRepo).save(captor.capture());
        assertThat(captor.getValue().getPurchaseId()).isEqualTo(77L);
        assertThat(captor.getValue().getSesionCajaId()).isEqualTo(55L);
    }

    @Test
    void abrirCajaConsultaElTurnoDelPuntoYNoGuardaNadaSiLoRechaza() {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Estás fuera de tu horario de trabajo"))
                .when(controlDeTurno).validarApertura(any(Caja.class), eq(7));

        assertThatThrownBy(() -> service.abrirCaja(apertura("50")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fuera de tu horario");

        verify(sesionCajaRepository, never()).saveAndFlush(any(SesionCaja.class));
        verify(auditLogService, never()).log(eq(7), eq("ABRIR_CAJA"), any(), any());
    }

    @Test
    void abrirCajaDentroDelTurnoValidaElPuntoYAbre() {
        SesionCajaResponse r = service.abrirCaja(apertura("80.00"));

        verify(controlDeTurno).validarApertura(any(Caja.class), eq(7));
        assertThat(r.getEstado()).isEqualTo(EstadoSesionCaja.ABIERTA);
    }
}
