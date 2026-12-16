package veterinaria.vargasvet.ers.seguridad;

import veterinaria.vargasvet.domain.entity.CodigoRecuperacionPlataforma;
import veterinaria.vargasvet.domain.entity.SegundoFactorPlataforma;
import veterinaria.vargasvet.repository.CodigoRecuperacionPlataformaRepository;
import veterinaria.vargasvet.repository.SegundoFactorPlataformaRepository;
import veterinaria.vargasvet.security.CifradoSegundoFactor;
import veterinaria.vargasvet.security.Totp;
import veterinaria.vargasvet.util.AppClock;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/** Deja activo el segundo factor de una cuenta de plataforma y entrega códigos de recuperación de un solo uso. */
final class SegundoFactorDePrueba {

    private static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom AZAR = new SecureRandom();

    private SegundoFactorDePrueba() {
    }

    static List<String> sembrar(Integer usuarioId, int codigos, SegundoFactorPlataformaRepository factores,
                                CodigoRecuperacionPlataformaRepository recuperacion, CifradoSegundoFactor cifrado) {
        SegundoFactorPlataforma factor = new SegundoFactorPlataforma();
        factor.setUsuarioId(usuarioId);
        factor.setSecretoCifrado(cifrado.cifrar(Totp.codificarBase32(Totp.secretoNuevo()), "segundo-factor:" + usuarioId));
        factor.setActivo(true);
        factor.setCreadoAt(AppClock.now());
        factor.setActivadoAt(AppClock.now());
        factores.save(factor);

        List<String> entregados = new ArrayList<>();
        for (int i = 0; i < codigos; i++) {
            StringBuilder codigo = new StringBuilder();
            for (int j = 0; j < 10; j++) {
                codigo.append(ALFABETO.charAt(AZAR.nextInt(ALFABETO.length())));
            }
            CodigoRecuperacionPlataforma fila = new CodigoRecuperacionPlataforma();
            fila.setUsuarioId(usuarioId);
            fila.setCodigoHash(cifrado.huella(codigo.toString()));
            fila.setCreadoAt(AppClock.now());
            recuperacion.save(fila);
            entregados.add(codigo.toString());
        }
        return entregados;
    }
}
