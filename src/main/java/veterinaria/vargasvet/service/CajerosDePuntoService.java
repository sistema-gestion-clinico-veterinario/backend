package veterinaria.vargasvet.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Caja;
import veterinaria.vargasvet.domain.entity.CajaCajero;
import veterinaria.vargasvet.domain.entity.Empleado;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.dto.response.AvisoHorarioCajeroResponse;
import veterinaria.vargasvet.dto.response.CajeroDePuntoResponse;
import veterinaria.vargasvet.dto.response.CajerosDePuntoResponse;
import veterinaria.vargasvet.dto.response.PuntoCobroAsignadoResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CajaCajeroRepository;
import veterinaria.vargasvet.repository.CajaRepository;
import veterinaria.vargasvet.repository.EmpleadoRepository;
import veterinaria.vargasvet.repository.HorarioDeEmpleado;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.util.AppClock;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CajerosDePuntoService {

    private final CajaRepository cajaRepository;
    private final CajaCajeroRepository cajaCajeroRepository;
    private final EmpleadoRepository empleadoRepository;
    private final UsuarioRepository usuarioRepository;
    private final AuditLogService auditLogService;
    private final TurnoDeCajero turnoDeCajero;

    @Transactional(readOnly = true)
    public CajerosDePuntoResponse listar(Integer companyId, Long cajaId) {
        validarEmpresa(companyId);
        asegurarAdministrador();
        buscar(companyId, cajaId);
        Set<Integer> asignados = idsAsignados(cajaId);
        Map<Integer, CajeroDePuntoResponse> candidatos = candidatos(companyId);
        List<CajeroDePuntoResponse> delPunto = asignados.stream()
                .map(id -> candidatos.getOrDefault(id, desconocido(id)))
                .sorted(Comparator.comparing(c -> c.nombre().toLowerCase()))
                .toList();
        List<CajeroDePuntoResponse> libres = candidatos.values().stream()
                .filter(c -> !asignados.contains(c.usuarioId()))
                .toList();
        return new CajerosDePuntoResponse(delPunto, libres);
    }

    @Transactional
    public CajerosDePuntoResponse reemplazar(Integer companyId, Long cajaId, List<Integer> usuarioIds) {
        validarEmpresa(companyId);
        asegurarAdministrador();
        Caja caja = buscar(companyId, cajaId);
        Set<Integer> pedidos = new LinkedHashSet<>(usuarioIds);
        Map<Integer, CajeroDePuntoResponse> candidatos = candidatos(companyId);
        Set<Integer> actuales = idsAsignados(cajaId);
        for (Integer id : pedidos) {
            if (!candidatos.containsKey(id) && !actuales.contains(id)) {
                throw new IllegalArgumentException("Solo se puede asignar personal activo de esta sede");
            }
        }
        List<Integer> quitar = actuales.stream().filter(id -> !pedidos.contains(id)).toList();
        if (!quitar.isEmpty()) {
            cajaCajeroRepository.deleteByCajaIdAndUsuarioIdIn(cajaId, quitar);
        }
        String quien = SecurityUtils.getCurrentUserEmail();
        for (Integer id : pedidos) {
            if (!actuales.contains(id)) {
                CajaCajero fila = new CajaCajero();
                fila.setCajaId(cajaId);
                fila.setUsuarioId(id);
                fila.setCompanyId(companyId);
                fila.setAsignadoAt(AppClock.now());
                fila.setAsignadoPor(quien);
                cajaCajeroRepository.save(fila);
            }
        }
        auditLogService.log(companyId, "ASIGNAR_CAJEROS_PUNTO_COBRO", "Caja",
                "Actualizó los cajeros del punto de cobro «" + caja.getNombre() + "» (" + pedidos.size() + " asignados)");
        return listar(companyId, cajaId);
    }

    @Transactional(readOnly = true)
    public List<PuntoCobroAsignadoResponse> misPuntos(Integer companyId) {
        validarEmpresa(companyId);
        if (esAdministrador()) {
            return cajaRepository.findByCompanyIdOrderByNombreAsc(companyId).stream()
                    .map(c -> new PuntoCobroAsignadoResponse(c.getId(), c.getNombre(), c.isActiva())).toList();
        }
        Integer usuarioId = SecurityUtils.getCurrentUserId();
        if (usuarioId == null) {
            return List.of();
        }
        Set<Long> ids = cajaCajeroRepository.findByUsuarioIdAndCompanyId(usuarioId, companyId).stream()
                .map(CajaCajero::getCajaId).collect(Collectors.toSet());
        return cajaRepository.findByCompanyIdOrderByNombreAsc(companyId).stream()
                .filter(c -> ids.contains(c.getId()))
                .map(c -> new PuntoCobroAsignadoResponse(c.getId(), c.getNombre(), c.isActiva())).toList();
    }

    @Transactional(readOnly = true)
    public Caja puntoVisible(Integer companyId, Long cajaId) {
        validarEmpresa(companyId);
        Caja caja = buscar(companyId, cajaId);
        if (esAdministrador()) {
            return caja;
        }
        Integer usuarioId = SecurityUtils.getCurrentUserId();
        if (usuarioId == null || !cajaCajeroRepository.existsByCajaIdAndUsuarioId(cajaId, usuarioId)) {
            throw new AccessDeniedException("No tienes asignado este punto de cobro");
        }
        return caja;
    }

    @Transactional(readOnly = true)
    public List<CajeroDePuntoResponse> asignadosDe(Long cajaId, Integer companyId) {
        Map<Integer, CajeroDePuntoResponse> candidatos = candidatos(companyId);
        return idsAsignados(cajaId).stream().map(id -> candidatos.getOrDefault(id, desconocido(id)))
                .sorted(Comparator.comparing(c -> c.nombre().toLowerCase())).toList();
    }

    private Set<Integer> idsAsignados(Long cajaId) {
        return cajaCajeroRepository.findByCajaId(cajaId).stream()
                .map(CajaCajero::getUsuarioId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<Integer, CajeroDePuntoResponse> candidatos(Integer companyId) {
        Map<Integer, CajeroDePuntoResponse> porId = new LinkedHashMap<>();
        Map<Long, List<HorarioDeEmpleado>> horarios = turnoDeCajero.vigentesDeLaEmpresa(companyId, AppClock.today());
        empleadoRepository.findAllByCompanyId(companyId).stream()
                .filter(e -> Boolean.TRUE.equals(e.getEstado()) && e.getUser() != null)
                .sorted(Comparator.comparing(e -> nombreDe(e.getUser()).toLowerCase()))
                .forEach(e -> {
                    Usuario u = e.getUser();
                    List<HorarioDeEmpleado> filas = horarios.getOrDefault(e.getId(), List.of());
                    porId.putIfAbsent(u.getId(), new CajeroDePuntoResponse(u.getId(), nombreDe(u), u.getEmail(),
                            turnoDeCajero.resumen(filas), filas.isEmpty()));
                });
        return porId;
    }

    @Transactional(readOnly = true)
    public AvisoHorarioCajeroResponse avisoDeHorario(Integer companyId, Long empleadoId) {
        validarEmpresa(companyId);
        asegurarAdministrador();
        Empleado empleado = empleadoRepository.findByIdAndCompanyId(empleadoId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Empleado no encontrado"));
        Usuario usuario = empleado.getUser();
        if (usuario == null) {
            return new AvisoHorarioCajeroResponse("", List.of(), null, false);
        }
        Set<Long> ids = cajaCajeroRepository.findByUsuarioIdAndCompanyId(usuario.getId(), companyId).stream()
                .map(CajaCajero::getCajaId).collect(Collectors.toSet());
        List<String> puntos = cajaRepository.findByCompanyIdOrderByNombreAsc(companyId).stream()
                .filter(c -> ids.contains(c.getId())).map(Caja::getNombre).toList();
        TurnoDeCajero.Estado turno = turnoDeCajero.de(empleado.getId(), AppClock.now());
        return new AvisoHorarioCajeroResponse(nombreDe(usuario), puntos, turno.resumen(), !turno.tieneHorario());
    }

    private CajeroDePuntoResponse desconocido(Integer usuarioId) {
        return usuarioRepository.findById(usuarioId)
                .map(u -> new CajeroDePuntoResponse(u.getId(), nombreDe(u), u.getEmail()))
                .orElseGet(() -> new CajeroDePuntoResponse(usuarioId, "Usuario " + usuarioId, null));
    }

    private static String nombreDe(Usuario u) {
        String completo = ((u.getNombre() == null ? "" : u.getNombre()) + " "
                + (u.getApellido() == null ? "" : u.getApellido())).trim();
        return completo.isEmpty() ? String.valueOf(u.getEmail()) : completo;
    }

    private Caja buscar(Integer companyId, Long cajaId) {
        return cajaRepository.findByIdAndCompanyId(cajaId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Punto de cobro no encontrado"));
    }

    private boolean esAdministrador() {
        return SecurityUtils.isAdmin() || SecurityUtils.isSuperAdmin();
    }

    private void asegurarAdministrador() {
        if (!esAdministrador()) {
            throw new AccessDeniedException("Solo un administrador puede asignar cajeros");
        }
    }

    private void validarEmpresa(Integer companyId) {
        if (companyId == null) {
            throw new IllegalArgumentException("Debe seleccionar una sede");
        }
        if (!SecurityUtils.isSuperAdmin()) {
            Integer actual = SecurityUtils.getCurrentCompanyId();
            if (actual == null || !actual.equals(companyId)) {
                throw new IllegalArgumentException("No puede operar la caja de otra sede");
            }
        }
    }
}
