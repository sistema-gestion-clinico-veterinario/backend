package veterinaria.vargasvet.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import veterinaria.vargasvet.domain.entity.Company;
import veterinaria.vargasvet.domain.entity.CompanyOperatingHour;
import veterinaria.vargasvet.domain.enums.DiaSemana;
import veterinaria.vargasvet.dto.request.CompanyDTO;
import veterinaria.vargasvet.dto.request.CompanyOperatingHourDTO;
import veterinaria.vargasvet.dto.response.CompanyListResponse;
import veterinaria.vargasvet.exception.ResourceNotFoundException;
import veterinaria.vargasvet.repository.CompanyOperatingHourRepository;
import veterinaria.vargasvet.repository.CompanyRepository;
import veterinaria.vargasvet.security.SecurityUtils;
import veterinaria.vargasvet.service.AuditLogService;
import veterinaria.vargasvet.service.CompanyService;
import veterinaria.vargasvet.service.CompanyRoleProvisioningService;
import veterinaria.vargasvet.util.BusinessValidator;
import org.springframework.security.access.AccessDeniedException;

@Service
@RequiredArgsConstructor
public class CompanyServiceImpl implements CompanyService {

    private final CompanyRepository companyRepository;
    private final CompanyOperatingHourRepository companyOperatingHourRepository;
    private final BusinessValidator businessValidator;
    private final CompanyRoleProvisioningService companyRoleProvisioningService;
    private final veterinaria.vargasvet.service.ClinicalTemplateService clinicalTemplateService;
    private final AuditLogService auditLogService;
    private final veterinaria.vargasvet.service.PortalPropietarioPolicyService portalPropietarioPolicyService;

    @Override
    public CompanyDTO getCompanyInfo() {
        Integer companyId = SecurityUtils.getCurrentCompanyId();
        Company company;
        
        if (companyId != null) {
            company = companyRepository.findById(companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Empresa no encontrada con ID: " + companyId));
        } else if (SecurityUtils.isSuperAdmin()) {
            company = companyRepository.findFirstByOrderByIdAsc()
                    .orElseThrow(() -> new ResourceNotFoundException("No se ha configurado ninguna empresa aún"));
        } else {
            throw new AccessDeniedException("El usuario no tiene una empresa asignada");
        }
        return mapToDTO(company);
    }

    @Override
    @Transactional
    public CompanyDTO updateCompanyInfo(CompanyDTO dto) {
        Integer id = dto.getId();
        if (id == null) {
            Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
            if (currentCompanyId != null) {
                return update(currentCompanyId, dto);
            }
            if (!SecurityUtils.isSuperAdmin()) {
                throw new AccessDeniedException("El usuario no tiene una empresa asignada");
            }
            return companyRepository.findFirstByOrderByIdAsc()
                    .map(c -> update(c.getId(), dto)).orElseGet(() -> save(dto));
        }
        return update(id, dto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CompanyListResponse> listarTodas(int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("name").ascending());
        if (SecurityUtils.isSuperAdmin()) {
            return companyRepository.findAll(pageable).map(this::toListResponse);
        }

        Integer companyId = SecurityUtils.getCurrentCompanyId();
        if (companyId == null) {
            throw new IllegalArgumentException("No se pudo determinar la empresa del usuario autenticado");
        }

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa no encontrada con ID: " + companyId));
        List<CompanyListResponse> content = page == 0 ? List.of(toListResponse(company)) : List.of();
        return new PageImpl<>(content, pageable, 1);
    }

    @Override
    public CompanyDTO findById(Integer id) {
        validarAccesoEmpresa(id);
        return companyRepository.findById(id)
                .map(this::mapToDTO)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa no encontrada con ID: " + id));
    }

    @Override
    @Transactional
    public CompanyDTO save(CompanyDTO dto) {
        Company company = new Company();
        updateEntityFromDTO(company, dto);
        company.setSlug(resolveSlugForCreate(dto));
        company.setActivo(true);
        company.setCreatedAt(LocalDateTime.now());
        company.setCreatedBy(SecurityUtils.getCurrentUserEmail());
        company.setUpdatedAt(LocalDateTime.now());
        company.setUpdatedBy(SecurityUtils.getCurrentUserEmail());
        Company savedCompany = companyRepository.save(company);
        companyRoleProvisioningService.ensureRequiredRoles(savedCompany);
        // Algunos consumidores y pruebas unitarias construyen este servicio sin el
        // provisionador opcional. En ejecución normal Spring siempre lo inyecta.
        if (clinicalTemplateService != null) {
            clinicalTemplateService.provisionDefault(savedCompany);
        }
        saveOperatingHours(savedCompany, dto.getOperatingHours());

        auditLogService.log(savedCompany.getId(), "CREAR_EMPRESA", "Empresa",
                "Se creó la empresa " + savedCompany.getName());

        return mapToDTO(savedCompany);
    }

    @Override
    @Transactional
    public CompanyDTO update(Integer id, CompanyDTO dto) {
        validarAccesoEmpresa(id);
        Company company = companyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa no encontrada con ID: " + id));
        if (!company.isActivo() && !SecurityUtils.isSuperAdmin()) {
            throw new IllegalStateException("La empresa está inactiva. Solo un super administrador puede modificarla.");
        }
        veterinaria.vargasvet.domain.enums.ModoAccesoPropietario modoAnterior =
                company.getModoAccesoPropietario();
        updateEntityFromDTO(company, dto);
        if (dto.getSlug() != null && !dto.getSlug().isBlank()
                && !slugify(dto.getSlug()).equals(company.getSlug())) {
            if (!SecurityUtils.isSuperAdmin()) {
                throw new AccessDeniedException(
                        "Solo el administrador de la plataforma puede cambiar la URL de acceso de la clínica.");
            }
            company.setSlug(resolveSlugForUpdate(company.getId(), dto.getSlug()));
        }
        company.setUpdatedAt(LocalDateTime.now());
        company.setUpdatedBy(SecurityUtils.getCurrentUserEmail());
        Company savedCompany = companyRepository.save(company);
        int accesosActualizados = portalPropietarioPolicyService.aplicarCambio(
                savedCompany, modoAnterior, savedCompany.getModoAccesoPropietario());
        saveOperatingHours(savedCompany, dto.getOperatingHours());

        auditLogService.log(savedCompany.getId(), "ACTUALIZAR_EMPRESA", "Empresa",
                "Se actualizó la configuración de la empresa " + savedCompany.getName()
                        + (accesosActualizados > 0
                            ? (savedCompany.getModoAccesoPropietario()
                                    == veterinaria.vargasvet.domain.enums.ModoAccesoPropietario.SOLO_GESTION_INTERNA
                                ? ". Accesos de propietarios revocados: " + accesosActualizados
                                : ". Accesos de propietarios reactivados: " + accesosActualizados)
                            : ""));

        return mapToDTO(savedCompany);
    }

    @Override
    @Transactional
    public CompanyListResponse toggleActivo(Integer id) {
        Company company = companyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa no encontrada con ID: " + id));
        company.setActivo(!company.isActivo());
        company.setUpdatedAt(LocalDateTime.now());
        company.setUpdatedBy(SecurityUtils.getCurrentUserEmail());
        Company savedCompany = companyRepository.save(company);

        auditLogService.log(savedCompany.getId(),
                savedCompany.isActivo() ? "ACTIVAR_EMPRESA" : "DESACTIVAR_EMPRESA", "Empresa",
                (savedCompany.isActivo() ? "Se activó" : "Se desactivó") + " la empresa " + savedCompany.getName());

        return toListResponse(savedCompany);
    }

    @Override
    @Transactional(readOnly = true)
    public veterinaria.vargasvet.dto.response.CompanyBrandingResponse findBrandingBySlug(String slug) {
        Company company = companyRepository.findBySlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Empresa no encontrada"));
        return new veterinaria.vargasvet.dto.response.CompanyBrandingResponse(
                company.getName(), company.getLogoUrl(), company.getColorPrimario());
    }

    @Override
    public java.util.List<veterinaria.vargasvet.dto.response.CompanySearchResultResponse> searchByName(String query) {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.length() < 2) {
            return java.util.List.of();
        }
        return companyRepository.findTop10ByNameContainingIgnoreCaseAndActivoTrueOrderByNameAsc(trimmed).stream()
                .map(c -> new veterinaria.vargasvet.dto.response.CompanySearchResultResponse(
                        c.getName(), c.getSlug(), c.getLogoUrl()))
                .toList();
    }

    private void validarAccesoEmpresa(Integer companyId) {
        if (SecurityUtils.isSuperAdmin()) return;

        Integer currentCompanyId = SecurityUtils.getCurrentCompanyId();
        if (currentCompanyId == null || !currentCompanyId.equals(companyId)) {
            throw new AccessDeniedException("No tiene permiso para acceder a otra empresa");
        }
    }

    private void updateEntityFromDTO(Company company, CompanyDTO dto) {
        company.setName(dto.getName());
        company.setRuc(dto.getRuc());
        company.setAddress(dto.getAddress());
        company.setPhone(dto.getPhone());
        company.setEmail(dto.getEmail());
        company.setLogoUrl(dto.getLogoUrl());
        company.setWebsite(dto.getWebsite());
        company.setDescription(dto.getDescription());
        company.setBusinessHours(dto.getBusinessHours());
        if (dto.getModoAccesoPropietario() != null) {
            company.setModoAccesoPropietario(dto.getModoAccesoPropietario());
        }
        if (dto.getColorPrimario() != null && !dto.getColorPrimario().isBlank()) {
            company.setColorPrimario(dto.getColorPrimario());
        }
    }

    /** El slug lo decide explicitamente quien crea la empresa - nunca se
     * deriva del nombre ni se le agrega un sufijo en silencio (dos empresas
     * podrian compartir nombre o el mismo slug "base"; sus flujos de login
     * deben quedar inequivocamente separados, nunca fusionados/adivinados).
     * Si el slug pedido ya esta en uso, se rechaza. */
    private String resolveSlugForCreate(CompanyDTO dto) {
        if (dto.getSlug() == null || dto.getSlug().isBlank()) {
            throw new IllegalArgumentException("El slug es obligatorio");
        }
        String requested = slugify(dto.getSlug());
        if (companyRepository.existsBySlug(requested)) {
            throw new IllegalArgumentException("El slug ya está en uso por otra empresa");
        }
        return requested;
    }

    private String resolveSlugForUpdate(Integer companyId, String requestedSlug) {
        String base = slugify(requestedSlug);
        if (companyRepository.existsBySlugAndIdNot(base, companyId)) {
            throw new IllegalArgumentException("El slug ya está en uso por otra empresa");
        }
        return base;
    }

    private String slugify(String value) {
        String base = value.toLowerCase(java.util.Locale.ROOT)
                .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u")
                .replace("ñ", "n");
        base = base.replaceAll("[^a-z0-9]+", "-");
        base = base.replaceAll("(?:^-+)|(?:-+$)", "");
        return base;
    }

    private void saveOperatingHours(Company company, List<CompanyOperatingHourDTO> hoursDTO) {
        if (hoursDTO == null || hoursDTO.isEmpty()) return;
        
        for (CompanyOperatingHourDTO hDTO : hoursDTO) {
            DiaSemana dia = hDTO.getDiaSemana();
            CompanyOperatingHour hour = companyOperatingHourRepository
                    .findByCompanyIdAndDiaSemana(company.getId(), dia)
                    .orElse(new CompanyOperatingHour());
            
            hour.setCompany(company);
            hour.setDiaSemana(dia);
            hour.setOpeningTime(hDTO.getOpeningTime());
            hour.setClosingTime(hDTO.getClosingTime());
            hour.setIsOpen(hDTO.getIsOpen() != null ? hDTO.getIsOpen() : true);
            companyOperatingHourRepository.save(hour);
        }
    }

    private CompanyListResponse toListResponse(Company company) {
        CompanyListResponse response = new CompanyListResponse();
        response.setId(company.getId());
        response.setName(company.getName());
        response.setRuc(company.getRuc());
        response.setAddress(company.getAddress());
        response.setPhone(company.getPhone());
        response.setEmail(company.getEmail());
        response.setActivo(company.isActivo());
        response.setBusinessHours(company.getBusinessHours());
        response.setLogoUrl(company.getLogoUrl());
        response.setSlug(company.getSlug());
        response.setColorPrimario(company.getColorPrimario());
        return response;
    }

    private CompanyDTO mapToDTO(Company company) {
        CompanyDTO dto = new CompanyDTO();
        dto.setId(company.getId());
        dto.setName(company.getName());
        dto.setRuc(company.getRuc());
        dto.setAddress(company.getAddress());
        dto.setPhone(company.getPhone());
        dto.setEmail(company.getEmail());
        dto.setLogoUrl(company.getLogoUrl());
        dto.setWebsite(company.getWebsite());
        dto.setDescription(company.getDescription());
        dto.setBusinessHours(company.getBusinessHours());
        dto.setSlug(company.getSlug());
        dto.setColorPrimario(company.getColorPrimario());
        dto.setModoAccesoPropietario(company.getModoAccesoPropietario());
        dto.setCreatedAt(company.getCreatedAt());
        dto.setUpdatedAt(company.getUpdatedAt());
        dto.setCreatedBy(company.getCreatedBy());
        dto.setUpdatedBy(company.getUpdatedBy());
        
        dto.setOperatingHours(companyOperatingHourRepository.findByCompanyId(company.getId()).stream()
                .map(h -> {
                    CompanyOperatingHourDTO hDTO = new CompanyOperatingHourDTO();
                    hDTO.setDiaSemana(h.getDiaSemana());
                    hDTO.setOpeningTime(h.getOpeningTime());
                    hDTO.setClosingTime(h.getClosingTime());
                    hDTO.setIsOpen(h.getIsOpen());
                    return hDTO;
                }).collect(Collectors.toList()));
        
        return dto;
    }
}
