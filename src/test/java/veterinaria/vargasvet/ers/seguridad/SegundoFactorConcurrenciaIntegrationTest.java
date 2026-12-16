package veterinaria.vargasvet.ers.seguridad;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import veterinaria.vargasvet.domain.entity.CodigoRecuperacionPlataforma;
import veterinaria.vargasvet.domain.entity.EnlaceSegundoFactor;
import veterinaria.vargasvet.domain.entity.SegundoFactorPlataforma;
import veterinaria.vargasvet.repository.CodigoRecuperacionPlataformaRepository;
import veterinaria.vargasvet.repository.EnlaceSegundoFactorRepository;
import veterinaria.vargasvet.repository.SegundoFactorPlataformaRepository;
import veterinaria.vargasvet.util.AppClock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SegundoFactorConcurrenciaIntegrationTest {

    private static final int HEBRAS = 8;
    private static final int USUARIO = 987_654;

    @Autowired private SegundoFactorPlataformaRepository factores;
    @Autowired private CodigoRecuperacionPlataformaRepository recuperacion;
    @Autowired private EnlaceSegundoFactorRepository enlaces;
    @Autowired private PlatformTransactionManager transacciones;

    @AfterEach
    void limpiar() {
        TransactionTemplate tx = new TransactionTemplate(transacciones);
        tx.executeWithoutResult(estado -> {
            factores.deleteAll();
            recuperacion.deleteAll();
            enlaces.deleteAll();
        });
    }

    private int ganadores(Callable<Integer> intento) throws Exception {
        ExecutorService hebras = Executors.newFixedThreadPool(HEBRAS);
        CountDownLatch salida = new CountDownLatch(1);
        try {
            List<Future<Integer>> resultados = new ArrayList<>();
            for (int i = 0; i < HEBRAS; i++) {
                resultados.add(hebras.submit(() -> {
                    salida.await();
                    return new TransactionTemplate(transacciones).execute(estado -> {
                        try {
                            return intento.call();
                        } catch (Exception ex) {
                            throw new IllegalStateException(ex);
                        }
                    });
                }));
            }
            salida.countDown();
            int total = 0;
            for (Future<Integer> resultado : resultados) {
                total += resultado.get();
            }
            return total;
        } finally {
            hebras.shutdownNow();
        }
    }

    @Test
    void conVariasPeticionesALaVezUnMismoPasoSoloLoGanaUna() throws Exception {
        SegundoFactorPlataforma factor = new SegundoFactorPlataforma();
        factor.setUsuarioId(USUARIO);
        factor.setSecretoCifrado("x");
        factor.setActivo(true);
        factor.setCreadoAt(AppClock.now());
        factores.saveAndFlush(factor);

        int ganadores = ganadores(() -> factores.reclamarPaso(USUARIO, 100L));

        assertThat(ganadores).isEqualTo(1);
        assertThat(factores.findById(USUARIO).orElseThrow().getUltimoPaso()).isEqualTo(100L);
    }

    @Test
    void conVariasPeticionesALaVezUnMismoCodigoDeRecuperacionSoloLoGanaUna() throws Exception {
        CodigoRecuperacionPlataforma fila = new CodigoRecuperacionPlataforma();
        fila.setUsuarioId(USUARIO);
        fila.setCodigoHash("h".repeat(64));
        fila.setCreadoAt(AppClock.now());
        recuperacion.saveAndFlush(fila);

        int ganadores = ganadores(() -> recuperacion.marcarUsado(USUARIO, "h".repeat(64), AppClock.now()));

        assertThat(ganadores).isEqualTo(1);
    }

    @Test
    void conVariasPeticionesALaVezUnMismoEnlaceSoloSeConsumeUnaVez() throws Exception {
        EnlaceSegundoFactor enlace = new EnlaceSegundoFactor();
        enlace.setTokenHash("e".repeat(64));
        enlace.setUsuarioId(USUARIO);
        enlace.setExpiraAt(AppClock.now().plusMinutes(30));
        enlaces.saveAndFlush(enlace);

        int ganadores = ganadores(() -> enlaces.consumir("e".repeat(64), AppClock.now()));

        assertThat(ganadores).isEqualTo(1);
    }
}
