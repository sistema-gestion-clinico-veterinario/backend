package veterinaria.vargasvet.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EjecutorReenvioInvitacionesTest {

    private final EjecutorReenvioInvitaciones ejecutor = new EjecutorReenvioInvitaciones();

    @AfterEach
    void tearDown() {
        ejecutor.detener();
        SecurityContextHolder.clearContext();
    }

    @Test
    void laTareaVeLaSesionDeQuienLaPidio() throws Exception {
        Authentication sesion = new UsernamePasswordAuthenticationToken("admin@empresa.test", null, java.util.List.of());
        SecurityContextHolder.getContext().setAuthentication(sesion);
        AtomicReference<Authentication> vista = new AtomicReference<>();
        CountDownLatch fin = new CountDownLatch(1);

        ejecutor.ejecutar(() -> {
            vista.set(SecurityContextHolder.getContext().getAuthentication());
            fin.countDown();
        });

        assertThat(fin.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(vista.get()).isSameAs(sesion);
    }

    @Test
    void conTodosLosHilosOcupadosRechazaEnVezDeEncolar() throws Exception {
        CountDownLatch liberar = new CountDownLatch(1);
        CountDownLatch ocupados = new CountDownLatch(3);
        for (int i = 0; i < 3; i++) {
            ejecutor.ejecutar(() -> {
                ocupados.countDown();
                try {
                    liberar.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        assertThat(ocupados.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> ejecutor.ejecutar(() -> { }))
                .isInstanceOf(TaskRejectedException.class);

        liberar.countDown();
    }
}
