package veterinaria.vargasvet.ers.clientes;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.ReenvioInvitacionesLote;
import veterinaria.vargasvet.domain.enums.EstadoLoteReenvio;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse;
import veterinaria.vargasvet.dto.response.ReenvioMasivoInvitacionesResponse.Resultado;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.repository.ReenvioInvitacionesLoteRepository;
import veterinaria.vargasvet.service.LoteReenvioInvitacionesStore;
import veterinaria.vargasvet.util.AppClock;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class LoteReenvioInvitacionesStoreIntegrationTest {

    @Autowired private CompanyRepository companyRepository;
    @Autowired private ReenvioInvitacionesLoteRepository repository;
    @PersistenceContext private EntityManager entityManager;

    private LoteReenvioInvitacionesStore store;
    private int secuencia;

    @BeforeEach
    void setUp() {
        store = new LoteReenvioInvitacionesStore(repository, companyRepository, new ObjectMapper());
    }

    private Company clinica() {
        secuencia++;
        Company company = new Company();
        company.setName("clinica-lote-" + secuencia);
        company.setSlug("clinica-lote-" + secuencia);
        return companyRepository.saveAndFlush(company);
    }

    @Test
    void soloHayUnEnvioEnCursoPorClinicaPeroOtraClinicaPuedeEnviar() {
        Company a = clinica();
        Company b = clinica();
        store.crear(a.getId(), 1, 5);

        assertThatThrownBy(() -> store.crear(a.getId(), 2, 3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("en curso");
        assertThat(store.crear(b.getId(), 3, 4).getEstado()).isEqualTo(EstadoLoteReenvio.EN_CURSO);
    }

    @Test
    void unEnvioTerminadoLiberaLaClinica() {
        Company a = clinica();
        Long id = store.crear(a.getId(), 1, 2).getId();

        store.terminar(id);

        assertThat(store.crear(a.getId(), 1, 2).getId()).isNotEqualTo(id);
    }

    @Test
    void unEnvioSinAvanceDeVariosMinutosSeInterrumpeYLiberaLaClinica() {
        Company a = clinica();
        ReenvioInvitacionesLote viejo = store.crear(a.getId(), 1, 2);
        viejo.setActualizadoAt(AppClock.now().minusMinutes(10));
        repository.saveAndFlush(viejo);

        ReenvioInvitacionesLote nuevo = store.crear(a.getId(), 1, 2);

        entityManager.clear();
        assertThat(nuevo.getId()).isNotEqualTo(viejo.getId());
        assertThat(repository.findById(viejo.getId()).orElseThrow().getEstado()).isEqualTo(EstadoLoteReenvio.INTERRUMPIDO);
    }

    @Test
    void elAvanceSeGuardaYSeLeeConElDetalleDeCadaCliente() {
        Company a = clinica();
        Long id = store.crear(a.getId(), 1, 3).getId();
        List<Resultado> resultados = List.of(
                new Resultado(10L, "ENVIADA", null),
                new Resultado(11L, "FALLIDA", "No pudimos enviar el correo"));

        boolean vigente = store.registrarAvance(id, 1, 0, 1, resultados);
        ReenvioMasivoInvitacionesResponse lectura = store.consultar(id, a.getId());

        assertThat(vigente).isTrue();
        assertThat(lectura.estado()).isEqualTo("EN_CURSO");
        assertThat(lectura.total()).isEqualTo(3);
        assertThat(lectura.procesadas()).isEqualTo(2);
        assertThat(lectura.enviadas()).isEqualTo(1);
        assertThat(lectura.fallidas()).isEqualTo(1);
        assertThat(lectura.resultados()).isEqualTo(resultados);
    }

    @Test
    void despuesDeTerminarOInterrumpirYaNoSeAceptaAvance() {
        Company a = clinica();
        Long id = store.crear(a.getId(), 1, 1).getId();

        store.interrumpir(id);

        assertThat(store.registrarAvance(id, 1, 0, 0, List.of())).isFalse();
        store.terminar(id);
        assertThat(store.consultar(id, a.getId()).estado()).isEqualTo("INTERRUMPIDO");
    }

    @Test
    void otraClinicaNoPuedeVerElEnvio() {
        Company a = clinica();
        Company b = clinica();
        Long id = store.crear(a.getId(), 1, 1).getId();

        assertThatThrownBy(() -> store.consultar(id, b.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(store.consultar(id, null).loteId()).isEqualTo(id);
    }

    @Test
    void alConsultarUnEnvioSinAvanceVencidoSeMuestraInterrumpido() {
        Company a = clinica();
        ReenvioInvitacionesLote lote = store.crear(a.getId(), 1, 1);
        lote.setActualizadoAt(AppClock.now().minusMinutes(10));
        repository.saveAndFlush(lote);

        assertThat(store.consultar(lote.getId(), a.getId()).estado()).isEqualTo("INTERRUMPIDO");
    }
}
