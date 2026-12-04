package veterinaria.vargasvet.ers.historias;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.MultipartFile;
import veterinaria.vargasvet.domain.entity.ArchivoClinico;
import veterinaria.vargasvet.domain.entity.Consulta;
import veterinaria.vargasvet.domain.enums.EstadoConsulta;
import veterinaria.vargasvet.domain.enums.RolePurpose;
import veterinaria.vargasvet.domain.enums.RoleScope;
import veterinaria.vargasvet.domain.enums.TipoArchivo;
import veterinaria.vargasvet.repository.ArchivoClinicoRepository;
import veterinaria.vargasvet.repository.ConsultaRepository;
import veterinaria.vargasvet.security.UsuarioPrincipal;
import veterinaria.vargasvet.service.StorageService;
import veterinaria.vargasvet.service.impl.ArchivoClinicoServiceImpl;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RF32Test {

    private ConsultaRepository consultaRepository;
    private ArchivoClinicoRepository archivoRepository;
    private StorageService storageService;
    private ArchivoClinicoServiceImpl service;

    @BeforeEach
    void setUp() {
        consultaRepository = mock(ConsultaRepository.class);
        archivoRepository = mock(ArchivoClinicoRepository.class);
        storageService = mock(StorageService.class);
        service = new ArchivoClinicoServiceImpl(consultaRepository, archivoRepository, storageService,
                mock(veterinaria.vargasvet.service.AuditLogService.class));

        UsuarioPrincipal principal = new UsuarioPrincipal(
                1, "superadmin@vargasvet.test", "", List.of(), null,
                1, RoleScope.PLATFORM, RolePurpose.PLATFORM_ADMIN, 1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("[CP-RF32-01] Adjunta un PDF con tipo, descripción y fecha propia del documento, y permite consultarlo después")
    void adjuntaArchivoPermitidoYLoLista() {
        Consulta consulta = consultaAbierta(10L);
        MockMultipartFile file = new MockMultipartFile(
                "file", "hemograma.pdf", "application/pdf", "%PDF-prueba".getBytes());
        LocalDate fechaDocumento = LocalDate.now().minusDays(1);

        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consulta));
        when(storageService.storeBytes(any(byte[].class), any(), any(), any()))
                .thenReturn("clinical/hemograma.pdf");
        when(archivoRepository.save(any(ArchivoClinico.class))).thenAnswer(invocation -> {
            ArchivoClinico archivo = invocation.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(archivo, "onCreate");
            archivo.setId(99L);
            return archivo;
        });

        var response = service.subirArchivo(10L, file, TipoArchivo.LABORATORIO, "Hemograma inicial", fechaDocumento);
        when(archivoRepository.findByConsultaId(10L)).thenReturn(List.of(archivoDesde(response, consulta)));

        var archivos = service.listarPorConsulta(10L);

        assertThat(response.getId()).isEqualTo(99L);
        assertThat(response.getUrl()).isEqualTo("clinical/hemograma.pdf");
        assertThat(response.getDescripcion()).isEqualTo("Hemograma inicial");
        assertThat(response.getFechaDocumento())
                .as("RVA-034: debe persistirse y devolverse la fecha propia del examen/documento")
                .isEqualTo(fechaDocumento);
        assertThat(response.getFechaCarga())
                .as("La fecha/hora técnica de carga se conserva como metadato adicional, separado de fechaDocumento")
                .isNotNull();
        assertThat(archivos).singleElement().extracting("nombre").isEqualTo("hemograma.pdf");
    }

    @Test
    @DisplayName("[CP-RF32-01] Permite adjuntar una radiografía PNG y conserva su tipo MIME")
    void adjuntaRadiografiaPng() {
        Consulta consulta = consultaAbierta(10L);
        MockMultipartFile file = new MockMultipartFile(
                "file", "torax-lateral.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G'});

        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consulta));
        when(storageService.storeBytes(any(byte[].class), any(), any(), any()))
                .thenReturn("clinical/torax-lateral.png");
        when(archivoRepository.save(any(ArchivoClinico.class))).thenAnswer(invocation -> {
            ArchivoClinico archivo = invocation.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(archivo, "onCreate");
            archivo.setId(100L);
            return archivo;
        });

        var response = service.subirArchivo(
                10L, file, TipoArchivo.RADIOGRAFIA, "Proyección lateral de tórax", LocalDate.now());

        assertThat(response.getNombre()).isEqualTo("torax-lateral.png");
        assertThat(response.getTipoMime()).isEqualTo("image/png");
        verify(storageService).storeBytes(any(byte[].class),
                org.mockito.ArgumentMatchers.eq(".png"),
                org.mockito.ArgumentMatchers.eq("image/png"),
                org.mockito.ArgumentMatchers.eq("torax-lateral.png"));
    }

    @Test
    @DisplayName("[CP-RF32-01][RVA-034] Rechaza la carga sin la fecha propia del examen o documento")
    void rechazaArchivoSinFechaDocumento() {
        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consultaAbierta(10L)));
        MockMultipartFile file = new MockMultipartFile(
                "file", "hemograma.pdf", "application/pdf", "%PDF-prueba".getBytes());

        assertThatThrownBy(() -> service.subirArchivo(10L, file, TipoArchivo.LABORATORIO, "Hemograma", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fecha");

        verify(storageService, never()).storeBytes(any(), any(), any(), any());
        verify(archivoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF32-01][RVA-034] Rechaza una fecha de documento futura")
    void rechazaArchivoConFechaDocumentoFutura() {
        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consultaAbierta(10L)));
        MockMultipartFile file = new MockMultipartFile(
                "file", "hemograma.pdf", "application/pdf", "%PDF-prueba".getBytes());

        assertThatThrownBy(() -> service.subirArchivo(10L, file, TipoArchivo.LABORATORIO, "Hemograma",
                LocalDate.now().plusDays(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("futura");

        verify(storageService, never()).storeBytes(any(), any(), any(), any());
        verify(archivoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF32-02][RVA-033] Rechaza una carga sin descripción sin almacenar ni persistir")
    void rechazaArchivoSinDescripcionSinEfectos() {
        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consultaAbierta(10L)));
        MockMultipartFile file = new MockMultipartFile(
                "file", "hemograma.pdf", "application/pdf", "%PDF-prueba".getBytes());

        assertThatThrownBy(() -> service.subirArchivo(10L, file, TipoArchivo.LABORATORIO, null, LocalDate.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("descripción");

        verify(storageService, never()).storeBytes(any(), any(), any(), any());
        verify(archivoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF32-02] Rechaza una extensión no permitida sin almacenar ni persistir")
    void rechazaExtensionNoPermitidaSinEfectos() {
        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consultaAbierta(10L)));
        MockMultipartFile file = new MockMultipartFile(
                "file", "resultado.exe", "application/octet-stream", new byte[]{1});

        assertThatThrownBy(() -> service.subirArchivo(10L, file, TipoArchivo.LABORATORIO, "Resultado", LocalDate.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Extensión no permitida");

        verify(storageService, never()).storeBytes(any(), any(), any(), any());
        verify(archivoRepository, never()).save(any());
    }

    @Test
    @DisplayName("[CP-RF32-02] Rechaza más de 20 MB sin almacenar ni persistir")
    void rechazaArchivoDemasiadoGrandeSinEfectos() {
        when(consultaRepository.findById(10L)).thenReturn(Optional.of(consultaAbierta(10L)));
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(20L * 1024 * 1024 + 1);

        assertThatThrownBy(() -> service.subirArchivo(10L, file, TipoArchivo.LABORATORIO, "Resultado", LocalDate.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("20 MB");

        verify(storageService, never()).storeBytes(any(), any(), any(), any());
        verify(archivoRepository, never()).save(any());
    }

    private Consulta consultaAbierta(Long id) {
        Consulta consulta = new Consulta();
        consulta.setId(id);
        consulta.setEstado(EstadoConsulta.ABIERTA);
        return consulta;
    }

    private ArchivoClinico archivoDesde(veterinaria.vargasvet.dto.response.ArchivoClinicoResponse response,
                                        Consulta consulta) {
        ArchivoClinico archivo = new ArchivoClinico();
        archivo.setId(response.getId());
        archivo.setConsulta(consulta);
        archivo.setNombre(response.getNombre());
        archivo.setTipo(response.getTipo());
        archivo.setTipoMime(response.getTipoMime());
        archivo.setTamanioBytes(response.getTamanioBytes());
        archivo.setUrl(response.getUrl());
        archivo.setDescripcion(response.getDescripcion());
        archivo.setSubidoPor(response.getSubidoPor());
        return archivo;
    }
}
