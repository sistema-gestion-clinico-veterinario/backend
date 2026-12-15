package veterinaria.vargasvet.ers.clientes;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.Usuario;
import veterinaria.vargasvet.domain.entity.UsuarioEmpresaCredencial;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.UsuarioEmpresaCredencialRepository;
import veterinaria.vargasvet.repository.UsuarioRepository;
import veterinaria.vargasvet.util.AppClock;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class CredencialListaRepositoryIntegrationTest {

    @Autowired private CompanyRepository companyRepository;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private UsuarioEmpresaCredencialRepository credencialRepository;

    private int secuencia;

    private Company clinica(String slug) {
        Company company = new Company();
        company.setName(slug);
        company.setSlug(slug);
        return companyRepository.saveAndFlush(company);
    }

    private Usuario usuario() {
        secuencia++;
        Usuario usuario = new Usuario();
        usuario.setEmail("inv" + secuencia + "@prueba.test");
        usuario.setUsername("inv" + secuencia);
        return usuarioRepository.saveAndFlush(usuario);
    }

    private void credencial(Usuario usuario, Company company, boolean contrasena, boolean google) {
        UsuarioEmpresaCredencial c = new UsuarioEmpresaCredencial();
        c.setUsuario(usuario);
        c.setCompany(company);
        c.setPassword("hash");
        c.setPasswordChanged(contrasena);
        c.setActivatedWithGoogle(google);
        c.setCreatedAt(AppClock.now());
        credencialRepository.saveAndFlush(c);
    }

    @Test
    void laCredencialListaSeMideEnLaClinicaConsultadaYNoEnOtra() {
        Company a = clinica("clinica-c");
        Company b = clinica("clinica-d");
        Usuario soloEnB = usuario();
        credencial(soloEnB, b, true, false);
        credencial(soloEnB, a, false, false);
        Usuario conContrasenaEnA = usuario();
        credencial(conContrasenaEnA, a, true, false);
        Usuario conGoogleEnA = usuario();
        credencial(conGoogleEnA, a, false, true);
        Usuario sinNada = usuario();
        credencial(sinNada, a, false, false);
        List<Integer> todos = List.of(soloEnB.getId(), conContrasenaEnA.getId(), conGoogleEnA.getId(), sinNada.getId());

        Set<Integer> listasEnA = credencialRepository.usuariosConCredencialListaEnEmpresa(todos, a.getId());

        assertThat(listasEnA).containsExactlyInAnyOrder(conContrasenaEnA.getId(), conGoogleEnA.getId());
        assertThat(credencialRepository.usuariosConContrasenaCreada(todos)).contains(soloEnB.getId());
    }
}
