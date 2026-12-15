package veterinaria.vargasvet.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import veterinaria.vargasvet.domain.entity.MovimientoCaja;
import veterinaria.vargasvet.domain.enums.TipoMovimiento;
import veterinaria.vargasvet.domain.enums.ConceptoMovimiento;
import veterinaria.vargasvet.domain.enums.MetodoPago;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface MovimientoCajaRepository extends JpaRepository<MovimientoCaja, Long> {

    Page<MovimientoCaja> findByCompanyIdOrderByFechaDesc(Integer companyId, Pageable pageable);

    Page<MovimientoCaja> findByCompanyIdAndFechaBetweenOrderByFechaDesc(
            Integer companyId, LocalDateTime desde, LocalDateTime hasta, Pageable pageable);

    @Query("SELECT COALESCE(SUM(m.monto), 0) FROM MovimientoCaja m " +
           "WHERE m.companyId = :cId AND m.tipo = :tipo AND m.fecha BETWEEN :desde AND :hasta")
    BigDecimal sumByTipo(@Param("cId") Integer companyId,
                         @Param("tipo") TipoMovimiento tipo,
                         @Param("desde") LocalDateTime desde,
                         @Param("hasta") LocalDateTime hasta);

    @Query("SELECT COALESCE(SUM(m.monto), 0) FROM MovimientoCaja m " +
           "WHERE m.companyId = :cId AND m.tipo = :tipo AND m.metodoPago = :metodo " +
           "AND m.fecha BETWEEN :desde AND :hasta")
    BigDecimal sumByTipoAndMetodo(@Param("cId") Integer companyId,
                                  @Param("tipo") TipoMovimiento tipo,
                                  @Param("metodo") MetodoPago metodoPago,
                                  @Param("desde") LocalDateTime desde,
                                  @Param("hasta") LocalDateTime hasta);

    @Query("SELECT COALESCE(SUM(m.monto), 0) FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId = :sesionId AND m.tipo = :tipo AND m.metodoPago = :metodo")
    BigDecimal sumBySesionAndTipoAndMetodo(@Param("sesionId") Long sesionId,
                                           @Param("tipo") TipoMovimiento tipo,
                                           @Param("metodo") MetodoPago metodoPago);

    @Query("SELECT COALESCE(SUM(m.monto), 0) FROM MovimientoCaja m " +
           "WHERE m.companyId = :cId AND m.tipo = :tipo AND m.concepto = :concepto " +
           "AND m.fecha BETWEEN :desde AND :hasta")
    BigDecimal sumByTipoAndConcepto(@Param("cId") Integer companyId,
                                     @Param("tipo") TipoMovimiento tipo,
                                     @Param("concepto") ConceptoMovimiento concepto,
                                     @Param("desde") LocalDateTime desde,
                                     @Param("hasta") LocalDateTime hasta);

    boolean existsByCitaIdAndTipo(Long citaId, TipoMovimiento tipo);

    interface TotalDigitalDeSesion {
        Long getSesionId();
        MetodoPago getMetodoPago();
        TipoMovimiento getTipo();
        BigDecimal getTotal();
    }

    @Query("SELECT m.sesionCajaId AS sesionId, m.metodoPago AS metodoPago, m.tipo AS tipo, SUM(m.monto) AS total " +
           "FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId IN :sesionIds AND m.metodoPago IN :metodos " +
           "GROUP BY m.sesionCajaId, m.metodoPago, m.tipo")
    List<TotalDigitalDeSesion> totalesPorMetodoDeLasSesiones(@Param("sesionIds") Collection<Long> sesionIds,
                                                             @Param("metodos") Collection<MetodoPago> metodos);

    interface TotalDelPunto {
        Long getSesionId();
        String getRegistradoPor();
        TipoMovimiento getTipo();
        ConceptoMovimiento getConcepto();
        MetodoPago getMetodoPago();
        Long getCantidad();
        BigDecimal getTotal();
    }

    @Query("SELECT m.sesionCajaId AS sesionId, m.registradoPor AS registradoPor, m.tipo AS tipo, " +
           "m.concepto AS concepto, m.metodoPago AS metodoPago, COUNT(m) AS cantidad, SUM(m.monto) AS total " +
           "FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId IN :sesionIds AND m.fecha BETWEEN :desde AND :hasta " +
           "GROUP BY m.sesionCajaId, m.registradoPor, m.tipo, m.concepto, m.metodoPago")
    List<TotalDelPunto> totalesDelPunto(@Param("sesionIds") Collection<Long> sesionIds,
                                        @Param("desde") LocalDateTime desde,
                                        @Param("hasta") LocalDateTime hasta);

    @Query("SELECT DISTINCT m.purchaseId FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId IN :sesionIds AND m.fecha BETWEEN :desde AND :hasta " +
           "AND m.tipo = veterinaria.vargasvet.domain.enums.TipoMovimiento.INGRESO " +
           "AND m.concepto = veterinaria.vargasvet.domain.enums.ConceptoMovimiento.VENTA_PRODUCTO " +
           "AND m.purchaseId IS NOT NULL")
    List<Long> comprasDeVentasDelPunto(@Param("sesionIds") Collection<Long> sesionIds,
                                       @Param("desde") LocalDateTime desde,
                                       @Param("hasta") LocalDateTime hasta);

    @Query("SELECT DISTINCT m.citaId FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId IN :sesionIds AND m.fecha BETWEEN :desde AND :hasta " +
           "AND m.tipo = veterinaria.vargasvet.domain.enums.TipoMovimiento.INGRESO " +
           "AND m.concepto = veterinaria.vargasvet.domain.enums.ConceptoMovimiento.PAGO_CITA " +
           "AND m.citaId IS NOT NULL " +
           "AND NOT EXISTS (SELECT 1 FROM MovimientoCaja d WHERE d.citaId = m.citaId " +
           "AND d.tipo = veterinaria.vargasvet.domain.enums.TipoMovimiento.DEVOLUCION)")
    List<Long> citasCobradasEnElPunto(@Param("sesionIds") Collection<Long> sesionIds,
                                      @Param("desde") LocalDateTime desde,
                                      @Param("hasta") LocalDateTime hasta);

    @Query("SELECT COUNT(p), COALESCE(SUM(p.montoRecibido - p.total), 0) FROM Purchase p " +
           "WHERE p.montoRecibido IS NOT NULL AND p.montoRecibido > p.total AND p.id IN (" +
           "SELECT m.purchaseId FROM MovimientoCaja m WHERE m.sesionCajaId IN :sesionIds " +
           "AND m.fecha BETWEEN :desde AND :hasta " +
           "AND m.tipo = veterinaria.vargasvet.domain.enums.TipoMovimiento.INGRESO " +
           "AND m.metodoPago = veterinaria.vargasvet.domain.enums.MetodoPago.EFECTIVO AND m.purchaseId IS NOT NULL)")
    List<Object[]> vueltosDelPunto(@Param("sesionIds") Collection<Long> sesionIds,
                                   @Param("desde") LocalDateTime desde,
                                   @Param("hasta") LocalDateTime hasta);

    interface TotalPorDia {
        java.time.LocalDate getDia();
        TipoMovimiento getTipo();
        Long getCantidad();
        BigDecimal getTotal();
    }

    @Query("SELECT CAST(m.fecha AS date) AS dia, m.tipo AS tipo, COUNT(m) AS cantidad, SUM(m.monto) AS total " +
           "FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId IN :sesionIds AND m.fecha BETWEEN :desde AND :hasta " +
           "AND m.tipo IN (veterinaria.vargasvet.domain.enums.TipoMovimiento.INGRESO, " +
           "veterinaria.vargasvet.domain.enums.TipoMovimiento.EGRESO) " +
           "GROUP BY CAST(m.fecha AS date), m.tipo")
    List<TotalPorDia> totalesPorDia(@Param("sesionIds") Collection<Long> sesionIds,
                                    @Param("desde") LocalDateTime desde,
                                    @Param("hasta") LocalDateTime hasta);

    interface TotalPorHora {
        Integer getHora();
        Long getCantidad();
        BigDecimal getTotal();
    }

    @Query("SELECT EXTRACT(HOUR FROM m.fecha) AS hora, COUNT(m) AS cantidad, SUM(m.monto) AS total " +
           "FROM MovimientoCaja m " +
           "WHERE m.sesionCajaId IN :sesionIds AND m.fecha BETWEEN :desde AND :hasta " +
           "AND m.tipo = veterinaria.vargasvet.domain.enums.TipoMovimiento.INGRESO " +
           "GROUP BY EXTRACT(HOUR FROM m.fecha)")
    List<TotalPorHora> totalesPorHora(@Param("sesionIds") Collection<Long> sesionIds,
                                      @Param("desde") LocalDateTime desde,
                                      @Param("hasta") LocalDateTime hasta);
}
