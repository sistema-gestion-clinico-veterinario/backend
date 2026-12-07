package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.SolicitudCancelacionDatos;
import veterinaria.vargasvet.domain.entity.SolicitudDerechoDatos;
import veterinaria.vargasvet.domain.enums.EstadoSolicitudCancelacion;
import veterinaria.vargasvet.domain.enums.EstadoSolicitudDerecho;
import veterinaria.vargasvet.dto.response.ResumenPlazosDerechosResponse;
import veterinaria.vargasvet.dto.response.ResumenPlazosDerechosResponse.Plazos;
import veterinaria.vargasvet.repository.SolicitudCancelacionDatosRepository;
import veterinaria.vargasvet.repository.SolicitudDerechoDatosRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;
import veterinaria.vargasvet.util.PlazoDerechos;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
public class PlazosDerechosService {

    private final SolicitudDerechoDatosRepository derechosRepository;
    private final SolicitudCancelacionDatosRepository cancelacionRepository;

    @Transactional(readOnly = true)
    public ResumenPlazosDerechosResponse resumen() {
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (companyId == null) {
            throw new AccessDeniedException("Seleccione una empresa");
        }
        LocalDate hoy = AppClock.today();
        LocalDate desde = hoy.minusMonths(PlazoDerechos.MESES_DE_MEDICION);

        Plazos acceso = calcular(derechosRepository.listar(companyId, null), hoy, desde,
                s -> s.getEstado() == EstadoSolicitudDerecho.ATENDIDA || s.getEstado() == EstadoSolicitudDerecho.RECHAZADA,
                SolicitudDerechoDatos::getFechaLimite, SolicitudDerechoDatos::getResueltaAt);
        Plazos cancelacion = calcular(cancelacionRepository.listar(companyId, null), hoy, desde,
                s -> s.getEstado() != EstadoSolicitudCancelacion.PENDIENTE,
                SolicitudCancelacionDatos::getFechaLimite, SolicitudCancelacionDatos::getResueltaAt);
        return new ResumenPlazosDerechosResponse(acceso, cancelacion, sumar(acceso, cancelacion),
                PlazoDerechos.META_PORCENTAJE_EN_PLAZO, PlazoDerechos.DIAS_HABILES_PARA_ALERTAR, desde);
    }

    private <T> Plazos calcular(List<T> solicitudes, LocalDate hoy, LocalDate desde, Predicate<T> resuelta,
                                Function<T, LocalDate> limite, Function<T, LocalDateTime> resueltaAt) {
        int abiertas = 0;
        int proximas = 0;
        int vencidas = 0;
        int resueltas = 0;
        int enPlazo = 0;
        for (T solicitud : solicitudes) {
            LocalDate fechaLimite = limite.apply(solicitud);
            if (!resuelta.test(solicitud)) {
                abiertas++;
                if (fechaLimite.isBefore(hoy)) {
                    vencidas++;
                } else if (PlazoDerechos.proximaAVencer(hoy, fechaLimite)) {
                    proximas++;
                }
                continue;
            }
            LocalDateTime cerradaEn = resueltaAt.apply(solicitud);
            if (cerradaEn != null && !cerradaEn.toLocalDate().isBefore(desde)) {
                resueltas++;
                if (PlazoDerechos.resueltaEnPlazo(cerradaEn, fechaLimite)) {
                    enPlazo++;
                }
            }
        }
        return plazos(abiertas, proximas, vencidas, resueltas, enPlazo);
    }

    private Plazos sumar(Plazos a, Plazos b) {
        return plazos(a.abiertas() + b.abiertas(), a.proximasAVencer() + b.proximasAVencer(),
                a.vencidas() + b.vencidas(), a.resueltas() + b.resueltas(),
                a.resueltasEnPlazo() + b.resueltasEnPlazo());
    }

    private Plazos plazos(int abiertas, int proximas, int vencidas, int resueltas, int enPlazo) {
        Integer porcentaje = resueltas == 0 ? null : (int) Math.floor(enPlazo * 100.0 / resueltas);
        Boolean cumple = porcentaje == null ? null : porcentaje >= PlazoDerechos.META_PORCENTAJE_EN_PLAZO;
        return new Plazos(abiertas, proximas, vencidas, resueltas, enPlazo, porcentaje, cumple);
    }
}
