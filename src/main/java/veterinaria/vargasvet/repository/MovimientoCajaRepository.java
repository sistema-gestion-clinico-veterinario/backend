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
}
