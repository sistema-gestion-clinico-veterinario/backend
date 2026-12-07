package veterinaria.vargasvet.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import veterinaria.vargasvet.domain.entity.Apoderado;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Mascota;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.enums.EspecieMascota;
import veterinaria.vargasvet.domain.enums.EstadoAccesoPortalPropietario;
import veterinaria.vargasvet.domain.enums.Genero;
import veterinaria.vargasvet.domain.enums.TipoDocumentoIdentidad;
import veterinaria.vargasvet.repository.ApoderadoRepository;
import veterinaria.vargasvet.repository.MascotaRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.util.AppClock;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PacientePorRegistrarService {

    private final ApoderadoRepository apoderadoRepository;
    private final MascotaRepository mascotaRepository;
    private final UsuarioRepository usuarioRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public Mascota paraEmpresa(Company company) {
        return buscar(company.getId()).orElseGet(() -> {
            entityManager.lock(company, LockModeType.PESSIMISTIC_WRITE);
            return buscar(company.getId()).orElseGet(() -> crear(company));
        });
    }

    private Optional<Mascota> buscar(Integer companyId) {
        return apoderadoRepository.findFirstByCompany_IdAndDatosPendientesTrue(companyId)
                .flatMap(a -> mascotaRepository.findFirstByApoderado_IdAndDatosPendientesTrue(a.getId()));
    }

    private Mascota crear(Company company) {
        Usuario usuario = new Usuario();
        usuario.setUsername("por-registrar-" + company.getId());
        usuario.setEmail("por-registrar-" + company.getId() + "@sin-datos.invalid");
        usuario.setNombre("Paciente");
        usuario.setApellido("por registrar");
        usuario.setCompany(company);
        usuario.setActivo(false);
        usuario.setEmailVerified(false);
        usuario = usuarioRepository.save(usuario);

        Apoderado apoderado = new Apoderado();
        apoderado.setUser(usuario);
        apoderado.setCompany(company);
        apoderado.setTipoDocumentoIdentidad(TipoDocumentoIdentidad.DNI);
        apoderado.setNumeroDocumento("POR-REGISTRAR");
        apoderado.setGenero(Genero.FEMENINO);
        apoderado.setEstado(true);
        apoderado.setEstadoAccesoPortal(EstadoAccesoPortalPropietario.SIN_ACCESO);
        apoderado.setFechaIngreso(AppClock.today());
        apoderado.setDatosPendientes(true);
        apoderado = apoderadoRepository.save(apoderado);

        Mascota mascota = new Mascota();
        mascota.setNombreCompleto("Mascota sin registrar");
        mascota.setEspecie(EspecieMascota.PERRO);
        mascota.setApoderado(apoderado);
        mascota.setUuid(UUID.randomUUID().toString());
        mascota.setDatosPendientes(true);
        return mascotaRepository.save(mascota);
    }
}
