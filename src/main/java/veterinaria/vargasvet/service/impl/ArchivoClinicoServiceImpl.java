package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import veterinaria.vargasvet.domain.entity.ArchivoClinico;
import veterinaria.vargasvet.domain.entity.Consulta;
import veterinaria.vargasvet.domain.enums.EstadoConsulta;
import veterinaria.vargasvet.domain.enums.TipoArchivo;
import veterinaria.vargasvet.dto.response.ArchivoClinicoResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.ArchivoClinicoRepository;
import veterinaria.vargasvet.repository.ConsultaRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.service.ArchivoClinicoService;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.StorageService;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.security.access.AccessDeniedException;

@Service
@RequiredArgsConstructor
public class ArchivoClinicoServiceImpl implements ArchivoClinicoService {

    private static final long MAX_TAMANIO_BYTES = 20L * 1024 * 1024;
    private static final String EXT_DCM = ".dcm";
    private static final String EXT_JPG = ".jpg";
    private static final String EXT_JPEG = ".jpeg";
    private static final String EXT_PNG = ".png";
    private static final String EXT_PDF = ".pdf";
    private static final String MIME_JPEG = "image/jpeg";
    private static final String MIME_PNG = "image/png";

    private static final Set<String> EXTENSIONES_RADIOGRAFIA = Set.of(EXT_DCM, EXT_JPG, EXT_JPEG, EXT_PNG);
    private static final Set<String> EXTENSIONES_LABORATORIO = Set.of(EXT_JPG, EXT_JPEG, EXT_PNG, EXT_PDF);
    private static final Set<String> EXTENSIONES_DOCUMENTO   = Set.of(".docx", ".doc");
    private static final Set<String> EXTENSIONES_IMAGEN      = Set.of(EXT_JPG, EXT_JPEG, EXT_PNG);
    private static final Set<String> EXTENSIONES_ECOGRAFIA   = Set.of(EXT_JPG, EXT_JPEG, EXT_PNG, EXT_PDF);
    private static final Set<String> EXTENSIONES_OTRO        = Set.of(EXT_DCM, EXT_PDF, EXT_JPG, EXT_JPEG, EXT_PNG, ".docx", ".doc");

    private static final Set<String> MIMES_RADIOGRAFIA = Set.of(
            "application/dicom", "application/octet-stream", MIME_JPEG, MIME_PNG);
    private static final Set<String> MIMES_LABORATORIO = Set.of(
            MIME_JPEG, MIME_PNG, "application/pdf");
    private static final Set<String> MIMES_DOCUMENTO = Set.of(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/msword",
            "application/octet-stream");
    private static final Set<String> MIMES_IMAGEN = Set.of(MIME_JPEG, MIME_PNG);
    private static final Pattern HAS_LETTER_OR_NUMBER = Pattern.compile(".*[\\p{L}\\p{N}].*");
    private static final Pattern HAS_LETTER = Pattern.compile(".*\\p{L}.*");
    private static final Pattern UNSAFE_TEXT = Pattern.compile(".*[{}\\[\\]<>*|\\\\^~`=@].*");
    private static final Pattern XSS_SIGNAL = Pattern.compile("(?i).*(<\\s*script|javascript:|on\\w+\\s*=|</?\\s*[a-z][^>]*>).*");

    private final ConsultaRepository consultaRepository;
    private final ArchivoClinicoRepository archivoClinicoRepository;
    private final StorageService storageService;
    private final AuditLogService auditLogService;

    @Override
    @Transactional
    public ArchivoClinicoResponse subirArchivo(Long consultaId, MultipartFile file, TipoArchivo tipo, String descripcion,
                                                LocalDate fechaDocumento) {
        Consulta consulta = consultaRepository.findById(consultaId)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + consultaId));

        assertConsultaAccess(consulta);

        if (fechaDocumento == null) {
            throw new IllegalArgumentException("La fecha del examen o documento adjunto es obligatoria");
        }
        if (fechaDocumento.isAfter(veterinaria.vargasvet.util.AppClock.today())) {
            throw new IllegalArgumentException("La fecha del examen o documento adjunto no puede ser futura");
        }

        if (consulta.getEstado() == EstadoConsulta.CERRADA && !puedeModificarArchivoCerrado()) {
            throw new IllegalArgumentException("No se pueden cargar archivos en una historia clínica cerrada");
        }

        if (file.isEmpty()) {
            throw new IllegalArgumentException("El archivo está vacío");
        }

        if (file.getSize() > MAX_TAMANIO_BYTES) {
            throw new IllegalArgumentException("El archivo supera el tamaño máximo permitido de 20 MB");
        }

        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
        String extension = originalFilename.contains(".")
                ? originalFilename.substring(originalFilename.lastIndexOf("."))
                : "";

        validarTipoYExtension(tipo, extension, file.getContentType());

        byte[] fileBytes;
        try {
            fileBytes = file.getBytes();
        } catch (IOException e) {
            throw new RuntimeException("Error al leer el archivo", e);
        }

        if (extension.equals(EXT_DCM)) {
            validarCabeceraDicom(fileBytes);
        }

        String descripcionNormalizada = normalizarDescripcion(descripcion);
        if (descripcionNormalizada == null) {
            throw new IllegalArgumentException("La descripción del archivo clínico es obligatoria");
        }
        String filename = storageService.storeBytes(fileBytes, extension, file.getContentType(), file.getOriginalFilename());

        ArchivoClinico archivo = new ArchivoClinico();
        archivo.setConsulta(consulta);
        archivo.setNombre(file.getOriginalFilename());
        archivo.setTipo(tipo);
        archivo.setTipoMime(file.getContentType());
        archivo.setTamanioBytes(file.getSize());
        archivo.setUrl(filename);
        archivo.setDescripcion(descripcionNormalizada);
        archivo.setFechaDocumento(fechaDocumento);
        archivo.setSubidoPor(SecurityUtils.getCurrentUserEmail());

        ArchivoClinico saved = archivoClinicoRepository.save(archivo);

        auditLogService.log(companyIdDe(consulta), "SUBIR_ARCHIVO_CLINICO", "Historias Clínicas",
                "Se subió el archivo " + saved.getNombre() + " (" + tipo + ") para la mascota "
                        + nombreMascotaDe(consulta));

        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArchivoClinicoResponse> listarPorConsulta(Long consultaId) {
        Consulta consulta = consultaRepository.findById(consultaId)
                .orElseThrow(() -> new ResourceNotFoundException("Consulta no encontrada con ID: " + consultaId));
        assertConsultaAccess(consulta);
        return archivoClinicoRepository.findByConsultaId(consultaId).stream()
                .map(this::toResponse)
                .toList();
    }

    private void validarTipoYExtension(TipoArchivo tipo, String extension, String mimeType) {
        if (tipo == TipoArchivo.RADIOGRAFIA) {
            if (!EXTENSIONES_RADIOGRAFIA.contains(extension)) {
                throw new IllegalArgumentException(
                        "Extensión no permitida para radiografías. Use: .dcm, .jpg, .jpeg, .png");
            }
            if (mimeType != null && !extension.equals(EXT_DCM) && !MIMES_RADIOGRAFIA.contains(mimeType)) {
                throw new IllegalArgumentException("Tipo de archivo no válido para radiografías");
            }
        } else if (tipo == TipoArchivo.LABORATORIO) {
            if (!EXTENSIONES_LABORATORIO.contains(extension)) {
                throw new IllegalArgumentException(
                        "Extensión no permitida para hemogramas. Use: .jpg, .jpeg, .png, .pdf");
            }
            if (mimeType != null && !MIMES_LABORATORIO.contains(mimeType)) {
                throw new IllegalArgumentException("Tipo de archivo no válido para hemogramas");
            }
        } else if (tipo == TipoArchivo.DOCUMENTO) {
            if (!EXTENSIONES_DOCUMENTO.contains(extension)) {
                throw new IllegalArgumentException(
                        "Extensión no permitida para documentos. Use: .docx, .doc");
            }
            if (mimeType != null && !MIMES_DOCUMENTO.contains(mimeType)) {
                throw new IllegalArgumentException("Tipo de archivo no válido para documentos Word");
            }
        } else if (tipo == TipoArchivo.IMAGEN) {
            if (!EXTENSIONES_IMAGEN.contains(extension)) {
                throw new IllegalArgumentException(
                        "Extensión no permitida para imágenes. Use: .jpg, .jpeg, .png");
            }
            if (mimeType != null && !MIMES_IMAGEN.contains(mimeType)) {
                throw new IllegalArgumentException("Tipo de archivo no válido para imágenes");
            }
        } else if (tipo == TipoArchivo.ECOGRAFIA) {
            if (!EXTENSIONES_ECOGRAFIA.contains(extension)) {
                throw new IllegalArgumentException(
                        "Extensión no permitida para ecografías. Use: .jpg, .jpeg, .png, .pdf");
            }
            if (mimeType != null && !MIMES_LABORATORIO.contains(mimeType)) {
                throw new IllegalArgumentException("Tipo de archivo no válido para ecografías");
            }
        } else if (tipo == TipoArchivo.OTRO || tipo == TipoArchivo.PDF) {
            if (!EXTENSIONES_OTRO.contains(extension)) {
                throw new IllegalArgumentException(
                        "Extensión no permitida. Use: .dcm, .pdf, .jpg, .jpeg, .png, .docx, .doc");
            }
        } else {
            throw new IllegalArgumentException("Tipo de archivo no válido.");
        }
    }

    private void validarCabeceraDicom(byte[] bytes) {
        if (bytes.length < 132) {
            throw new IllegalArgumentException("El archivo .dcm no tiene una cabecera DICOM válida");
        }
        if (bytes[128] != 'D' || bytes[129] != 'I' || bytes[130] != 'C' || bytes[131] != 'M') {
            throw new IllegalArgumentException("El archivo no es un DICOM válido (cabecera DICM ausente)");
        }
    }

    private String normalizarDescripcion(String descripcion) {
        if (descripcion == null || descripcion.isBlank()) {
            return null;
        }
        String value = descripcion.trim().replaceAll("[\\t\\x0B\\f\\r]+", " ").replaceAll(" {2,}", " ");
        if (value.length() > 300) {
            throw new IllegalArgumentException("La descripcion no debe superar 300 caracteres");
        }
        if (!HAS_LETTER_OR_NUMBER.matcher(value).matches() || !HAS_LETTER.matcher(value).matches()) {
            throw new IllegalArgumentException("La descripcion debe contener texto real, no solo numeros o simbolos");
        }
        if (UNSAFE_TEXT.matcher(value).matches() || XSS_SIGNAL.matcher(value).matches()) {
            throw new IllegalArgumentException("La descripcion contiene caracteres no permitidos");
        }
        return value;
    }

    @Override
    @Transactional(readOnly = true)
    public ArchivoClinicoResponse obtenerPorId(Long id) {
        ArchivoClinico archivo = archivoClinicoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Archivo no encontrado con ID: " + id));
        assertConsultaAccess(archivo.getConsulta());
        return toResponse(archivo);
    }

    @Override
    @Transactional(readOnly = true)
    public Resource servirContenido(Long id) {
        ArchivoClinico archivo = archivoClinicoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Archivo no encontrado con ID: " + id));
        assertConsultaAccess(archivo.getConsulta());
        return storageService.loadAsResource(archivo.getUrl());
    }

    @Override
    @Transactional
    public void eliminar(Long id) {
        ArchivoClinico archivo = archivoClinicoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Archivo no encontrado con ID: " + id));
        assertConsultaAccess(archivo.getConsulta());
        if (archivo.getConsulta().getEstado() == EstadoConsulta.CERRADA && !puedeModificarArchivoCerrado()) {
            throw new IllegalArgumentException("No se pueden eliminar archivos de una historia clínica cerrada");
        }
        Integer companyId = companyIdDe(archivo.getConsulta());
        String nombre = archivo.getNombre();
        String mascota = nombreMascotaDe(archivo.getConsulta());

        storageService.delete(archivo.getUrl());
        archivoClinicoRepository.delete(archivo);

        auditLogService.log(companyId, "ELIMINAR_ARCHIVO_CLINICO", "Historias Clínicas",
                "Se eliminó el archivo " + nombre + " de la mascota " + mascota);
    }

    private Integer companyIdDe(Consulta consulta) {
        if (consulta.getHistoriaClinica() == null || consulta.getHistoriaClinica().getMascota() == null
                || consulta.getHistoriaClinica().getMascota().getApoderado() == null
                || consulta.getHistoriaClinica().getMascota().getApoderado().getUser() == null
                || consulta.getHistoriaClinica().getMascota().getApoderado().getCompany() == null) {
            return null;
        }
        return consulta.getHistoriaClinica().getMascota().getApoderado().getCompany().getId();
    }

    private String nombreMascotaDe(Consulta consulta) {
        if (consulta.getHistoriaClinica() == null || consulta.getHistoriaClinica().getMascota() == null) {
            return "desconocida";
        }
        return consulta.getHistoriaClinica().getMascota().getNombreCompleto();
    }

    private boolean puedeModificarArchivoCerrado() {
        return SecurityUtils.isSuperAdmin() || SecurityUtils.isAdmin();
    }

    private void assertConsultaAccess(Consulta consulta) {
        if (SecurityUtils.isSuperAdmin()) return;
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        Integer ownerCompanyId = consulta.getHistoriaClinica().getMascota().getApoderado()
                .getCompany() != null
                ? consulta.getHistoriaClinica().getMascota().getApoderado().getCompany().getId()
                : null;
        if (companyId == null || !companyId.equals(ownerCompanyId)) {
            throw new AccessDeniedException("No tiene acceso a archivos clínicos de otra empresa");
        }
    }

    public ArchivoClinicoResponse toResponse(ArchivoClinico archivo) {
        ArchivoClinicoResponse response = new ArchivoClinicoResponse();
        response.setId(archivo.getId());
        response.setNombre(archivo.getNombre());
        response.setTipo(archivo.getTipo());
        response.setTipoMime(archivo.getTipoMime());
        response.setTamanioBytes(archivo.getTamanioBytes());
        response.setUrl(archivo.getUrl());
        response.setDescripcion(archivo.getDescripcion());
        response.setSubidoPor(archivo.getSubidoPor());
        response.setFechaCarga(archivo.getCreatedAt());
        response.setFechaDocumento(archivo.getFechaDocumento());
        return response;
    }
}
