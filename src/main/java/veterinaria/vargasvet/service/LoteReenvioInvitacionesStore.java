package veterinaria.vargasvet.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.ReenvioInvitacionesLote;
import veterinaria.vargasvet.domain.enums.EstadoLoteReenvio;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.Resultado;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.ReenvioInvitacionesLoteRepository;
import veterinaria.vargasvet.util.AppClock;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class LoteReenvioInvitacionesStore {

    static final Duration SIN_AVANCE_MAXIMO = Duration.ofMinutes(3);
    private static final TypeReference<List<Resultado>> LISTA_DE_RESULTADOS = new TypeReference<>() { };

    private final ReenvioInvitacionesLoteRepository repository;
    private final CompanyRepository companyRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public ReenvioInvitacionesLote crear(Integer companyId, Integer solicitadoPorId, int total) {
        companyRepository.lockById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró la clínica"));
        LocalDateTime ahora = AppClock.now();
        repository.interrumpirVencidos(companyId, ahora.minus(SIN_AVANCE_MAXIMO), ahora);
        if (repository.existsByCompanyIdAndEstado(companyId, EstadoLoteReenvio.EN_CURSO)) {
            throw new IllegalStateException("Ya hay un envío de invitaciones en curso. Espera a que termine");
        }
        ReenvioInvitacionesLote lote = new ReenvioInvitacionesLote();
        lote.setCompanyId(companyId);
        lote.setSolicitadoPorId(solicitadoPorId);
        lote.setEstado(EstadoLoteReenvio.EN_CURSO);
        lote.setTotal(total);
        lote.setCreadoAt(ahora);
        lote.setActualizadoAt(ahora);
        return repository.save(lote);
    }

    @Transactional
    public boolean registrarAvance(Long loteId, int enviadas, int omitidas, int fallidas, List<Resultado> resultados) {
        ReenvioInvitacionesLote lote = repository.findById(loteId).orElse(null);
        if (lote == null || lote.getEstado() != EstadoLoteReenvio.EN_CURSO) {
            return false;
        }
        lote.setProcesadas(resultados.size());
        lote.setEnviadas(enviadas);
        lote.setOmitidas(omitidas);
        lote.setFallidas(fallidas);
        lote.setResultados(escribir(resultados));
        lote.setActualizadoAt(AppClock.now());
        return true;
    }

    @Transactional
    public void terminar(Long loteId) {
        cerrar(loteId, EstadoLoteReenvio.TERMINADO);
    }

    @Transactional
    public void interrumpir(Long loteId) {
        cerrar(loteId, EstadoLoteReenvio.INTERRUMPIDO);
    }

    @Transactional
    public ReenvioMasivoInvitacionesResponse consultar(Long loteId, Integer companyIdRestringido) {
        ReenvioInvitacionesLote lote = repository.findById(loteId)
                .filter(l -> companyIdRestringido == null || companyIdRestringido.equals(l.getCompanyId()))
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró el envío de invitaciones"));
        LocalDateTime ahora = AppClock.now();
        if (lote.getEstado() == EstadoLoteReenvio.EN_CURSO
                && lote.getActualizadoAt().isBefore(ahora.minus(SIN_AVANCE_MAXIMO))) {
            lote.setEstado(EstadoLoteReenvio.INTERRUMPIDO);
            lote.setTerminadoAt(ahora);
        }
        return respuesta(lote);
    }

    public ReenvioMasivoInvitacionesResponse respuesta(ReenvioInvitacionesLote lote) {
        return new ReenvioMasivoInvitacionesResponse(lote.getId(), lote.getEstado().name(), lote.getTotal(),
                lote.getProcesadas(), lote.getEnviadas(), lote.getOmitidas(), lote.getFallidas(), leer(lote.getResultados()));
    }

    private void cerrar(Long loteId, EstadoLoteReenvio estado) {
        repository.findById(loteId).ifPresent(lote -> {
            if (lote.getEstado() == EstadoLoteReenvio.EN_CURSO) {
                LocalDateTime ahora = AppClock.now();
                lote.setEstado(estado);
                lote.setActualizadoAt(ahora);
                lote.setTerminadoAt(ahora);
            }
        });
    }

    private String escribir(List<Resultado> resultados) {
        try {
            return objectMapper.writeValueAsString(resultados);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo guardar el avance del envío", e);
        }
    }

    private List<Resultado> leer(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, LISTA_DE_RESULTADOS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo leer el avance del envío", e);
        }
    }
}
