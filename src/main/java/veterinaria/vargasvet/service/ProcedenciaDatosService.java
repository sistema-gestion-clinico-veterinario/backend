package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.ConsentimientoDatos;
import veterinaria.vargasvet.domain.entity.ProcedenciaDatoPersonal;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.AudienciaAvisoPrivacidad;
import veterinaria.vargasvet.domain.enums.EventoProcedencia;
import veterinaria.vargasvet.domain.enums.FinalidadDatos;
import veterinaria.vargasvet.domain.enums.FinalidadProcedencia;
import veterinaria.vargasvet.domain.enums.FuenteDatoPersonal;
import veterinaria.vargasvet.dto.response.ProcedenciaDatoResponse;
import veterinaria.vargasvet.repository.ConsentimientoDatosRepository;
import veterinaria.vargasvet.repository.ProcedenciaDatoPersonalRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProcedenciaDatosService {

    static final int MAXIMO_DE_REGISTROS = 50;
    private static final int LARGO_MAXIMO_DE_DATOS = 400;

    private final ProcedenciaDatoPersonalRepository repository;
    private final ConsentimientoDatosRepository consentimientoRepository;
    private final UsuarioRepository usuarioRepository;

    @Transactional
    public void registrar(Usuario titular, Integer companyId, EventoProcedencia evento, Collection<String> datos) {
        if (datos == null || datos.isEmpty()) {
            return;
        }
        Integer actorId = SecurityUtils.getCurrentUserId();
        ProcedenciaDatoPersonal registro = new ProcedenciaDatoPersonal();
        registro.setCompanyId(companyId);
        registro.setTitularUsuarioId(titular.getId());
        registro.setActorUsuarioId(actorId);
        registro.setEvento(evento);
        registro.setFuente(Objects.equals(actorId, titular.getId())
                ? FuenteDatoPersonal.INGRESADO_POR_EL_TITULAR
                : FuenteDatoPersonal.INGRESADO_POR_PERSONAL);
        registro.setFinalidad(FinalidadProcedencia.ATENCION_VETERINARIA);
        registro.setDatos(recortar(String.join(",", datos)));
        registro.setConstanciaAvisoId(constanciaDelAviso(titular.getId(), companyId));
        registro.setRegistradoEn(AppClock.now());
        repository.save(registro);
    }

    @Transactional(readOnly = true)
    public List<ProcedenciaDatoResponse> listar(Integer titularUsuarioId, Integer companyId) {
        List<ProcedenciaDatoPersonal> registros = repository.findByCompanyIdAndTitularUsuarioIdOrderByIdDesc(
                companyId, titularUsuarioId, PageRequest.of(0, MAXIMO_DE_REGISTROS));
        Map<Integer, String> actores = nombresDeActores(registros);
        Map<Long, ConsentimientoDatos> constancias = consentimientoRepository
                .findAllById(registros.stream().map(ProcedenciaDatoPersonal::getConstanciaAvisoId)
                        .filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(ConsentimientoDatos::getId, c -> c));
        return registros.stream().map(r -> {
            ConsentimientoDatos constancia = r.getConstanciaAvisoId() == null ? null : constancias.get(r.getConstanciaAvisoId());
            return new ProcedenciaDatoResponse(r.getId(), r.getEvento().name(), r.getFuente().name(),
                    r.getFuente().getDescripcion(), actores.get(r.getActorUsuarioId()),
                    List.of(r.getDatos().split(",")), r.getFinalidad().getDescripcion(),
                    constancia != null, constancia == null ? null : constancia.getAvisoVersion(), r.getRegistradoEn());
        }).toList();
    }

    private Long constanciaDelAviso(Integer titularId, Integer companyId) {
        return consentimientoRepository
                .findFirstByUsuarioIdAndCompanyIdAndFinalidadAndAvisoAudienciaOrderByIdDesc(
                        titularId, companyId, FinalidadDatos.ENTERADO, AudienciaAvisoPrivacidad.PROPIETARIOS_Y_AUTORIZADOS)
                .map(ConsentimientoDatos::getId).orElse(null);
    }

    private Map<Integer, String> nombresDeActores(List<ProcedenciaDatoPersonal> registros) {
        List<Integer> ids = registros.stream().map(ProcedenciaDatoPersonal::getActorUsuarioId)
                .filter(Objects::nonNull).distinct().toList();
        return usuarioRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Usuario::getId, u -> (u.getNombre() + " " + u.getApellido()).strip()));
    }

    private static String recortar(String datos) {
        return datos.length() <= LARGO_MAXIMO_DE_DATOS ? datos : datos.substring(0, LARGO_MAXIMO_DE_DATOS);
    }
}
