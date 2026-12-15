package veterinaria.vargasvet.service;

import jakarta.annotation.PreDestroy;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutor;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executor;

@Component
public class EjecutorReenvioInvitaciones {

    private final ThreadPoolTaskExecutor hilos = new ThreadPoolTaskExecutor();
    private final Executor conSeguridad;

    public EjecutorReenvioInvitaciones() {
        hilos.setCorePoolSize(3);
        hilos.setMaxPoolSize(3);
        hilos.setQueueCapacity(0);
        hilos.setAllowCoreThreadTimeOut(true);
        hilos.setKeepAliveSeconds(60);
        hilos.setThreadNamePrefix("ReenvioInvitaciones-");
        hilos.initialize();
        conSeguridad = new DelegatingSecurityContextExecutor(hilos);
    }

    public void ejecutar(Runnable tarea) {
        conSeguridad.execute(tarea);
    }

    @PreDestroy
    public void detener() {
        hilos.shutdown();
    }
}
