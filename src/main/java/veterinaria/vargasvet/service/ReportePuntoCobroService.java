package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.SesionCaja;
import veterinaria.vargasvet.domain.enums.EstadoSesionCaja;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.MetodoPago;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse.ProductoVendido;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse.Totales;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse.Turno;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse.Vendedor;
import veterinaria.vargasvet.dto.response.ReportePuntoCobroResponse.Vueltos;
import veterinaria.vargasvet.repository.DetalleCuentaCitaRepository;
import veterinaria.vargasvet.repository.MovimientoCajaRepository;
import veterinaria.vargasvet.repository.MovimientoCajaRepository.TotalDelPunto;
import veterinaria.vargasvet.repository.SesionCajaRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.repository.VentaLibreDetalleRepository;
import veterinaria.vargasvet.util.AppClock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReportePuntoCobroService {

    static final int MAXIMO_DIAS = 366;
    static final int PRODUCTOS_POR_RANKING = 5;

    private final CajerosDePuntoService cajerosDePuntoService;
    private final SesionCajaRepository sesionCajaRepository;
    private final MovimientoCajaRepository movimientoCajaRepository;
    private final VentaLibreDetalleRepository ventaLibreDetalleRepository;
    private final DetalleCuentaCitaRepository detalleCuentaCitaRepository;
    private final UsuarioRepository usuarioRepository;

    @Transactional(readOnly = true)
    public ReportePuntoCobroResponse reporte(Integer companyId, Long cajaId, LocalDate desde, LocalDate hasta) {
        Caja caja = cajerosDePuntoService.puntoVisible(companyId, cajaId);
        LocalDate fin = hasta != null ? hasta : AppClock.today();
        LocalDate ini = desde != null ? desde : fin.withDayOfMonth(1);
        if (ini.isAfter(fin)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la final");
        }
        if (ini.plusDays(MAXIMO_DIAS).isBefore(fin)) {
            throw new IllegalArgumentException("El rango máximo es de " + MAXIMO_DIAS + " días");
        }
        LocalDateTime desdeHora = ini.atStartOfDay();
        LocalDateTime hastaHora = fin.atTime(LocalTime.MAX);

        List<SesionCaja> sesiones = sesionCajaRepository.delPuntoEnElPeriodo(cajaId, desdeHora, hastaHora);
        List<Long> sesionIds = sesiones.stream().map(SesionCaja::getId).toList();
        List<TotalDelPunto> filas = sesionIds.isEmpty() ? List.of()
                : movimientoCajaRepository.totalesDelPunto(sesionIds, desdeHora, hastaHora);

        List<ProductoVendido> productos = productos(sesionIds, desdeHora, hastaHora);
        long unidades = productos.stream().mapToLong(ProductoVendido::cantidad).sum();
        Comparator<ProductoVendido> porCantidad = Comparator.comparingLong(ProductoVendido::cantidad)
                .thenComparing(ProductoVendido::nombre);
        List<ProductoVendido> masVendidos = productos.stream().sorted(porCantidad.reversed())
                .limit(PRODUCTOS_POR_RANKING).toList();
        List<ProductoVendido> menosVendidos = productos.stream().sorted(porCantidad)
                .limit(PRODUCTOS_POR_RANKING).toList();

        return new ReportePuntoCobroResponse(caja.getId(), caja.getNombre(), ini, fin,
                totales(filas, unidades), ingresosPorMetodo(filas),
                sesionIds.isEmpty() ? new Vueltos(0, BigDecimal.ZERO) : vueltos(sesionIds, desdeHora, hastaHora),
                masVendidos, menosVendidos, vendedores(filas, companyId), turnos(sesiones, filas),
                cajerosDePuntoService.asignadosDe(cajaId, companyId),
                porDia(sesionIds, ini, fin), porHora(sesionIds, desdeHora, hastaHora));
    }

    private List<ReportePuntoCobroResponse.Dia> porDia(List<Long> sesionIds, LocalDate ini, LocalDate fin) {
        Map<LocalDate, BigDecimal> ingresos = new HashMap<>();
        Map<LocalDate, BigDecimal> egresos = new HashMap<>();
        Map<LocalDate, Long> cobros = new HashMap<>();
        if (!sesionIds.isEmpty()) {
            for (MovimientoCajaRepository.TotalPorDia fila : movimientoCajaRepository
                    .totalesPorDia(sesionIds, ini.atStartOfDay(), fin.atTime(LocalTime.MAX))) {
                if (fila.getTipo() == TipoMovimiento.INGRESO) {
                    ingresos.put(fila.getDia(), fila.getTotal());
                    cobros.put(fila.getDia(), fila.getCantidad());
                } else {
                    egresos.put(fila.getDia(), fila.getTotal());
                }
            }
        }
        List<ReportePuntoCobroResponse.Dia> dias = new ArrayList<>();
        for (LocalDate dia = ini; !dia.isAfter(fin); dia = dia.plusDays(1)) {
            dias.add(new ReportePuntoCobroResponse.Dia(dia, ingresos.getOrDefault(dia, BigDecimal.ZERO),
                    egresos.getOrDefault(dia, BigDecimal.ZERO), cobros.getOrDefault(dia, 0L)));
        }
        return dias;
    }

    private List<ReportePuntoCobroResponse.Hora> porHora(List<Long> sesionIds, LocalDateTime desde, LocalDateTime hasta) {
        Map<Integer, MovimientoCajaRepository.TotalPorHora> porHora = new HashMap<>();
        if (!sesionIds.isEmpty()) {
            movimientoCajaRepository.totalesPorHora(sesionIds, desde, hasta)
                    .forEach(fila -> porHora.put(fila.getHora(), fila));
        }
        List<ReportePuntoCobroResponse.Hora> horas = new ArrayList<>();
        for (int hora = 0; hora < 24; hora++) {
            MovimientoCajaRepository.TotalPorHora fila = porHora.get(hora);
            horas.add(new ReportePuntoCobroResponse.Hora(hora, fila == null ? 0 : fila.getCantidad(),
                    fila == null ? BigDecimal.ZERO : fila.getTotal()));
        }
        return horas;
    }

    private Totales totales(List<TotalDelPunto> filas, long unidades) {
        BigDecimal ingresos = suma(filas, TipoMovimiento.INGRESO, null);
        BigDecimal egresos = suma(filas, TipoMovimiento.EGRESO, null);
        BigDecimal devoluciones = suma(filas, TipoMovimiento.DEVOLUCION, null);
        long ventas = cantidad(filas, TipoMovimiento.INGRESO, ConceptoMovimiento.VENTA_PRODUCTO);
        long citas = cantidad(filas, TipoMovimiento.INGRESO, ConceptoMovimiento.PAGO_CITA);
        long cobros = cantidad(filas, TipoMovimiento.INGRESO, null);
        BigDecimal promedio = cobros == 0 ? BigDecimal.ZERO
                : ingresos.divide(BigDecimal.valueOf(cobros), 2, RoundingMode.HALF_UP);
        return new Totales(ingresos, egresos, devoluciones, ingresos.subtract(egresos).subtract(devoluciones),
                cobros, ventas, citas, promedio, unidades);
    }

    private Map<String, BigDecimal> ingresosPorMetodo(List<TotalDelPunto> filas) {
        Map<MetodoPago, BigDecimal> porMetodo = new EnumMap<>(MetodoPago.class);
        for (MetodoPago metodo : MetodoPago.values()) {
            porMetodo.put(metodo, BigDecimal.ZERO);
        }
        filas.stream().filter(f -> f.getTipo() == TipoMovimiento.INGRESO && f.getMetodoPago() != null)
                .forEach(f -> porMetodo.merge(f.getMetodoPago(), f.getTotal(), BigDecimal::add));
        Map<String, BigDecimal> resultado = new LinkedHashMap<>();
        porMetodo.forEach((metodo, total) -> resultado.put(metodo.name(), total));
        return resultado;
    }

    private Vueltos vueltos(List<Long> sesionIds, LocalDateTime desde, LocalDateTime hasta) {
        List<Object[]> filas = movimientoCajaRepository.vueltosDelPunto(sesionIds, desde, hasta);
        if (filas.isEmpty() || filas.get(0)[0] == null) {
            return new Vueltos(0, BigDecimal.ZERO);
        }
        Object[] fila = filas.get(0);
        return new Vueltos(((Number) fila[0]).longValue(), new BigDecimal(fila[1].toString()));
    }

    private List<ProductoVendido> productos(List<Long> sesionIds, LocalDateTime desde, LocalDateTime hasta) {
        if (sesionIds.isEmpty()) {
            return List.of();
        }
        Map<Long, ProductoVendido> porProducto = new HashMap<>();
        List<Long> compras = movimientoCajaRepository.comprasDeVentasDelPunto(sesionIds, desde, hasta);
        if (!compras.isEmpty()) {
            ventaLibreDetalleRepository.productosDeLasVentas(compras).forEach(p ->
                    acumular(porProducto, p.getProductoId(), p.getNombre(), p.getCantidad(), p.getMonto()));
        }
        List<Long> citas = movimientoCajaRepository.citasCobradasEnElPunto(sesionIds, desde, hasta);
        if (!citas.isEmpty()) {
            detalleCuentaCitaRepository.productosDeLasCuentas(citas).forEach(p ->
                    acumular(porProducto, p.getProductoId(), p.getNombre(), p.getCantidad(), p.getMonto()));
        }
        return new ArrayList<>(porProducto.values());
    }

    private void acumular(Map<Long, ProductoVendido> destino, Long id, String nombre, Long cantidad, BigDecimal monto) {
        destino.merge(id, new ProductoVendido(id, nombre, cantidad == null ? 0 : cantidad, monto == null ? BigDecimal.ZERO : monto),
                (a, b) -> new ProductoVendido(id, a.nombre(), a.cantidad() + b.cantidad(), a.monto().add(b.monto())));
    }

    private List<Vendedor> vendedores(List<TotalDelPunto> filas, Integer companyId) {
        Map<String, long[]> cobros = new HashMap<>();
        Map<String, BigDecimal> ingresos = new HashMap<>();
        for (TotalDelPunto f : filas) {
            if (f.getTipo() != TipoMovimiento.INGRESO) {
                continue;
            }
            String quien = f.getRegistradoPor() == null ? "" : f.getRegistradoPor();
            cobros.computeIfAbsent(quien, k -> new long[1])[0] += f.getCantidad();
            ingresos.merge(quien, f.getTotal(), BigDecimal::add);
        }
        return cobros.entrySet().stream()
                .map(e -> new Vendedor(e.getKey().isEmpty() ? null : e.getKey(), nombreDe(e.getKey(), companyId),
                        e.getValue()[0], ingresos.get(e.getKey())))
                .sorted(Comparator.comparing(Vendedor::ingresos).reversed())
                .toList();
    }

    private List<Turno> turnos(List<SesionCaja> sesiones, List<TotalDelPunto> filas) {
        Map<Long, List<TotalDelPunto>> porSesion = filas.stream().collect(Collectors.groupingBy(TotalDelPunto::getSesionId));
        Map<Integer, String> nombres = new HashMap<>();
        return sesiones.stream().map(s -> {
            List<TotalDelPunto> propias = porSesion.getOrDefault(s.getId(), List.of());
            return new Turno(s.getId(), nombreDeUsuario(s.getAbiertaPorUsuarioId(), s.getAbiertaPor(), nombres),
                    nombreDeUsuario(s.getCerradaPorUsuarioId(), s.getCerradaPor(), nombres),
                    s.getAbiertaAt(), s.getCerradaAt(), s.getEstado() == EstadoSesionCaja.ABIERTA,
                    s.getMontoApertura(), suma(propias, TipoMovimiento.INGRESO, null),
                    suma(propias, TipoMovimiento.EGRESO, null), suma(propias, TipoMovimiento.DEVOLUCION, null),
                    s.getEfectivoEsperado(), s.getEfectivoContado(), s.getDiferencia(),
                    cantidad(propias, TipoMovimiento.INGRESO, null));
        }).toList();
    }

    private String nombreDeUsuario(Integer usuarioId, String respaldo, Map<Integer, String> cache) {
        if (usuarioId == null) {
            return respaldo;
        }
        return cache.computeIfAbsent(usuarioId, id -> usuarioRepository.findById(id)
                .map(u -> ((u.getNombre() == null ? "" : u.getNombre()) + " " + (u.getApellido() == null ? "" : u.getApellido())).trim())
                .filter(n -> !n.isEmpty()).orElse(respaldo == null ? "" : respaldo));
    }

    private String nombreDe(String email, Integer companyId) {
        if (email == null || email.isEmpty()) {
            return "Sin registrar";
        }
        return usuarioRepository.findByEmailAndCompanyId(email, companyId)
                .map(u -> ((u.getNombre() == null ? "" : u.getNombre()) + " " + (u.getApellido() == null ? "" : u.getApellido())).trim())
                .filter(n -> !n.isEmpty()).orElse(email);
    }

    private static BigDecimal suma(List<TotalDelPunto> filas, TipoMovimiento tipo, ConceptoMovimiento concepto) {
        return filas.stream().filter(f -> f.getTipo() == tipo && (concepto == null || f.getConcepto() == concepto))
                .map(TotalDelPunto::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static long cantidad(List<TotalDelPunto> filas, TipoMovimiento tipo, ConceptoMovimiento concepto) {
        return filas.stream().filter(f -> f.getTipo() == tipo && (concepto == null || f.getConcepto() == concepto))
                .mapToLong(TotalDelPunto::getCantidad).sum();
    }
}
