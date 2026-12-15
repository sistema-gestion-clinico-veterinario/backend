package veterinaria.vargasvet.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.SesionCaja;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.EstadoSesionCaja;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse;
import veterinaria.vargasvet.repository.DetalleCuentaCitaRepository;
import veterinaria.vargasvet.repository.MovimientoCajaRepository;
import veterinaria.vargasvet.repository.MovimientoCajaRepository.TotalDelPunto;
import veterinaria.vargasvet.repository.SesionCajaRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.repository.VentaLibreDetalleRepository;
import veterinaria.vargasvet.repository.VentaLibreDetalleRepository.ProductoVendidoEnElPeriodo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportePuntoCobroServiceTest {

    private static final int SEDE = 7;
    private static final LocalDate DESDE = LocalDate.of(2026, 12, 1);
    private static final LocalDate HASTA = LocalDate.of(2026, 12, 14);

    @Mock CajerosDePuntoService cajerosDePuntoService;
    @Mock SesionCajaRepository sesionCajaRepository;
    @Mock MovimientoCajaRepository movimientoCajaRepository;
    @Mock VentaLibreDetalleRepository ventaLibreDetalleRepository;
    @Mock DetalleCuentaCitaRepository detalleCuentaCitaRepository;
    @Mock UsuarioRepository usuarioRepository;

    private ReportePuntoCobroService service;

    @BeforeEach
    void setUp() {
        service = new ReportePuntoCobroService(cajerosDePuntoService, sesionCajaRepository, movimientoCajaRepository,
                ventaLibreDetalleRepository, detalleCuentaCitaRepository, usuarioRepository);
        Caja caja = new Caja();
        caja.setId(1L);
        caja.setNombre("Caja 1");
        lenient().when(cajerosDePuntoService.puntoVisible(SEDE, 1L)).thenReturn(caja);
        lenient().when(cajerosDePuntoService.asignadosDe(1L, SEDE)).thenReturn(List.of());
        lenient().when(movimientoCajaRepository.vueltosDelPunto(anyCollection(), any(), any())).thenReturn(List.of());
        lenient().when(usuarioRepository.findByEmailAndCompanyId("ana@x.pe", SEDE)).thenReturn(Optional.of(usuario("Ana", "Pérez")));
        lenient().when(usuarioRepository.findByEmailAndCompanyId("luis@x.pe", SEDE)).thenReturn(Optional.of(usuario("Luis", "Rojas")));
    }

    private Usuario usuario(String nombre, String apellido) {
        Usuario u = new Usuario();
        u.setNombre(nombre);
        u.setApellido(apellido);
        return u;
    }

    private SesionCaja sesion(long id, String abiertaPor, EstadoSesionCaja estado) {
        SesionCaja s = new SesionCaja();
        s.setId(id);
        s.setCajaId(1L);
        s.setEstado(estado);
        s.setAbiertaPor(abiertaPor);
        s.setAbiertaAt(LocalDateTime.of(2026, 12, 10, 8, 0));
        s.setMontoApertura(new BigDecimal("100.00"));
        return s;
    }

    private TotalDelPunto fila(long sesionId, String quien, TipoMovimiento tipo, ConceptoMovimiento concepto,
                               MetodoPago metodo, long cantidad, String total) {
        return new TotalDelPunto() {
            public Long getSesionId() { return sesionId; }
            public String getRegistradoPor() { return quien; }
            public TipoMovimiento getTipo() { return tipo; }
            public ConceptoMovimiento getConcepto() { return concepto; }
            public MetodoPago getMetodoPago() { return metodo; }
            public Long getCantidad() { return cantidad; }
            public BigDecimal getTotal() { return new BigDecimal(total); }
        };
    }

    private ProductoVendidoEnElPeriodo producto(long id, String nombre, long cantidad, String monto) {
        return new ProductoVendidoEnElPeriodo() {
            public Long getProductoId() { return id; }
            public String getSku() { return null; }
            public String getNombre() { return nombre; }
            public Long getCantidad() { return cantidad; }
            public BigDecimal getMonto() { return new BigDecimal(monto); }
        };
    }

    private void datosDelPunto() {
        when(sesionCajaRepository.delPuntoEnElPeriodo(any(), any(), any())).thenReturn(
                List.of(sesion(11, "luis@x.pe", EstadoSesionCaja.ABIERTA), sesion(10, "ana@x.pe", EstadoSesionCaja.CERRADA)));
        when(movimientoCajaRepository.totalesDelPunto(anyCollection(), any(), any())).thenReturn(List.of(
                fila(10, "ana@x.pe", TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.EFECTIVO, 3, "90.00"),
                fila(10, "ana@x.pe", TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA, MetodoPago.YAPE, 1, "60.00"),
                fila(10, "ana@x.pe", TipoMovimiento.EGRESO, ConceptoMovimiento.GASTO_OPERATIVO, MetodoPago.EFECTIVO, 1, "20.00"),
                fila(11, "luis@x.pe", TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO, MetodoPago.TARJETA, 2, "200.00"),
                fila(11, "luis@x.pe", TipoMovimiento.DEVOLUCION, ConceptoMovimiento.CANCELACION_DEVOLUCION, MetodoPago.EFECTIVO, 1, "10.00")));
    }

    @Test
    void totalizaIngresosEgresosDevolucionesYElTicketPromedio() {
        datosDelPunto();

        ReportePuntoCobroResponse r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.totales().ingresos()).isEqualByComparingTo("350.00");
        assertThat(r.totales().egresos()).isEqualByComparingTo("20.00");
        assertThat(r.totales().devoluciones()).isEqualByComparingTo("10.00");
        assertThat(r.totales().saldo()).isEqualByComparingTo("320.00");
        assertThat(r.totales().cobros()).isEqualTo(6);
        assertThat(r.totales().ventasDeProductos()).isEqualTo(5);
        assertThat(r.totales().cobrosDeCitas()).isEqualTo(1);
        assertThat(r.totales().ticketPromedio()).isEqualByComparingTo("58.33");
    }

    @Test
    void desgloseLosIngresosPorMetodoDePago() {
        datosDelPunto();

        var porMetodo = service.reporte(SEDE, 1L, DESDE, HASTA).ingresosPorMetodo();

        assertThat(porMetodo.get("EFECTIVO")).isEqualByComparingTo("90.00");
        assertThat(porMetodo.get("YAPE")).isEqualByComparingTo("60.00");
        assertThat(porMetodo.get("TARJETA")).isEqualByComparingTo("200.00");
        assertThat(porMetodo.get("PLIN")).isEqualByComparingTo("0");
    }

    @Test
    void ordenaALosVendedoresPorIngresosYUsaSuNombre() {
        datosDelPunto();

        var vendedores = service.reporte(SEDE, 1L, DESDE, HASTA).vendedores();

        assertThat(vendedores).extracting(v -> v.nombre()).containsExactly("Luis Rojas", "Ana Pérez");
        assertThat(vendedores.get(0).ingresos()).isEqualByComparingTo("200.00");
        assertThat(vendedores.get(1).cobros()).isEqualTo(4);
    }

    @Test
    void detallaCadaTurnoConSuCajeroYSusTotales() {
        datosDelPunto();

        var turnos = service.reporte(SEDE, 1L, DESDE, HASTA).turnos();

        assertThat(turnos).hasSize(2);
        var abierto = turnos.get(0);
        assertThat(abierto.sesionId()).isEqualTo(11L);
        assertThat(abierto.abierta()).isTrue();
        assertThat(abierto.ingresos()).isEqualByComparingTo("200.00");
        assertThat(abierto.devoluciones()).isEqualByComparingTo("10.00");
        var cerrado = turnos.get(1);
        assertThat(cerrado.ingresos()).isEqualByComparingTo("150.00");
        assertThat(cerrado.egresos()).isEqualByComparingTo("20.00");
        assertThat(cerrado.cobros()).isEqualTo(4);
        assertThat(cerrado.montoApertura()).isEqualByComparingTo("100.00");
    }

    @Test
    void reuneLosProductosDeVentasYDeCuentasDeCitasYArmaLosRankings() {
        datosDelPunto();
        when(movimientoCajaRepository.comprasDeVentasDelPunto(anyCollection(), any(), any())).thenReturn(List.of(5L, 6L));
        when(movimientoCajaRepository.citasCobradasEnElPunto(anyCollection(), any(), any())).thenReturn(List.of(40L));
        when(ventaLibreDetalleRepository.productosDeLasVentas(anyCollection())).thenReturn(List.of(
                producto(1, "Alimento", 10, "300.00"), producto(2, "Collar", 2, "40.00"), producto(3, "Juguete", 4, "60.00")));
        when(detalleCuentaCitaRepository.productosDeLasCuentas(anyCollection())).thenReturn(List.of(
                new DetalleCuentaCitaRepository.ProductoDeCuenta() {
                    public Long getProductoId() { return 2L; }
                    public String getNombre() { return "Collar"; }
                    public Long getCantidad() { return 1L; }
                    public BigDecimal getMonto() { return new BigDecimal("20.00"); }
                }));

        var r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.masVendidos()).extracting(p -> p.nombre()).containsExactly("Alimento", "Juguete", "Collar");
        assertThat(r.menosVendidos()).extracting(p -> p.nombre()).containsExactly("Collar", "Juguete", "Alimento");
        assertThat(r.masVendidos().get(2).cantidad()).isEqualTo(3);
        assertThat(r.masVendidos().get(2).monto()).isEqualByComparingTo("60.00");
        assertThat(r.totales().unidadesVendidas()).isEqualTo(17);
    }

    @Test
    void limitaLosRankingsACincoProductos() {
        datosDelPunto();
        when(movimientoCajaRepository.comprasDeVentasDelPunto(anyCollection(), any(), any())).thenReturn(List.of(5L));
        when(movimientoCajaRepository.citasCobradasEnElPunto(anyCollection(), any(), any())).thenReturn(List.of());
        List<ProductoVendidoEnElPeriodo> muchos = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            muchos.add(producto(i, "P" + i, i, "10.00"));
        }
        when(ventaLibreDetalleRepository.productosDeLasVentas(anyCollection())).thenReturn(muchos);

        var r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.masVendidos()).hasSize(5);
        assertThat(r.masVendidos().get(0).nombre()).isEqualTo("P8");
        assertThat(r.menosVendidos()).hasSize(5);
        assertThat(r.menosVendidos().get(0).nombre()).isEqualTo("P1");
    }

    @Test
    void informaLosVueltosEntregadosEnEfectivo() {
        datosDelPunto();
        when(movimientoCajaRepository.vueltosDelPunto(anyCollection(), any(), any()))
                .thenReturn(java.util.Collections.singletonList(new Object[]{2L, new BigDecimal("35.50")}));

        var r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.vueltos().operacionesConVuelto()).isEqualTo(2);
        assertThat(r.vueltos().totalVuelto()).isEqualByComparingTo("35.50");
    }

    @Test
    void unPuntoSinTurnosDevuelveElReporteEnCeroSinConsultarMovimientos() {
        when(sesionCajaRepository.delPuntoEnElPeriodo(any(), any(), any())).thenReturn(List.of());

        var r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.totales().ingresos()).isEqualByComparingTo("0");
        assertThat(r.totales().cobros()).isZero();
        assertThat(r.totales().ticketPromedio()).isEqualByComparingTo("0");
        assertThat(r.turnos()).isEmpty();
        assertThat(r.vendedores()).isEmpty();
        assertThat(r.masVendidos()).isEmpty();
        verify(movimientoCajaRepository, never()).totalesDelPunto(any(), any(), any());
    }

    @Test
    void rechazaUnRangoInvertidoOMayorAUnAnio() {
        assertThatThrownBy(() -> service.reporte(SEDE, 1L, HASTA, DESDE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.reporte(SEDE, 1L, LocalDate.of(2025, 1, 1), HASTA))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noConsultaNadaSiElUsuarioNoPuedeVerElPunto() {
        when(cajerosDePuntoService.puntoVisible(SEDE, 2L)).thenThrow(new AccessDeniedException("No tienes asignado este punto de cobro"));

        assertThatThrownBy(() -> service.reporte(SEDE, 2L, DESDE, HASTA)).isInstanceOf(AccessDeniedException.class);
        verify(sesionCajaRepository, never()).delPuntoEnElPeriodo(any(), any(), any());
    }

    @Test
    void rellenaConCeroLosDiasSinMovimientosYArmaLas24Horas() {
        datosDelPunto();
        when(movimientoCajaRepository.totalesPorDia(anyCollection(), any(), any())).thenReturn(List.of(
                new MovimientoCajaRepository.TotalPorDia() {
                    public LocalDate getDia() { return LocalDate.of(2026, 12, 3); }
                    public TipoMovimiento getTipo() { return TipoMovimiento.INGRESO; }
                    public Long getCantidad() { return 4L; }
                    public BigDecimal getTotal() { return new BigDecimal("120.00"); }
                },
                new MovimientoCajaRepository.TotalPorDia() {
                    public LocalDate getDia() { return LocalDate.of(2026, 12, 3); }
                    public TipoMovimiento getTipo() { return TipoMovimiento.EGRESO; }
                    public Long getCantidad() { return 1L; }
                    public BigDecimal getTotal() { return new BigDecimal("15.00"); }
                }));
        when(movimientoCajaRepository.totalesPorHora(anyCollection(), any(), any())).thenReturn(List.of(
                new MovimientoCajaRepository.TotalPorHora() {
                    public Integer getHora() { return 9; }
                    public Long getCantidad() { return 3L; }
                    public BigDecimal getTotal() { return new BigDecimal("75.00"); }
                }));

        var r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.porDia()).hasSize(14);
        assertThat(r.porDia().get(0).fecha()).isEqualTo(DESDE);
        assertThat(r.porDia().get(13).fecha()).isEqualTo(HASTA);
        var tres = r.porDia().get(2);
        assertThat(tres.ingresos()).isEqualByComparingTo("120.00");
        assertThat(tres.egresos()).isEqualByComparingTo("15.00");
        assertThat(tres.cobros()).isEqualTo(4);
        assertThat(r.porDia().get(3).ingresos()).isEqualByComparingTo("0");
        assertThat(r.porHora()).hasSize(24);
        assertThat(r.porHora().get(9).cobros()).isEqualTo(3);
        assertThat(r.porHora().get(9).ingresos()).isEqualByComparingTo("75.00");
        assertThat(r.porHora().get(10).cobros()).isZero();
    }

    @Test
    void sinTurnosLasSeriesVienenEnCeroSinConsultar() {
        when(sesionCajaRepository.delPuntoEnElPeriodo(any(), any(), any())).thenReturn(List.of());

        var r = service.reporte(SEDE, 1L, DESDE, HASTA);

        assertThat(r.porDia()).hasSize(14).allMatch(d -> d.ingresos().signum() == 0);
        assertThat(r.porHora()).hasSize(24).allMatch(h -> h.cobros() == 0);
        verify(movimientoCajaRepository, never()).totalesPorDia(any(), any(), any());
        verify(movimientoCajaRepository, never()).totalesPorHora(any(), any(), any());
    }
}
