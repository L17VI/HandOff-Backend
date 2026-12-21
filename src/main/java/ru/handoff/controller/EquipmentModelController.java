package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.CreateEquipmentModelRequest;
import ru.handoff.dto.EquipmentModelDetailDto;
import ru.handoff.dto.EquipmentModelDto;
import ru.handoff.dto.ModelAvailabilityCalendarDto;
import ru.handoff.dto.UpdateEquipmentModelRequest;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.EquipmentCatalogService;
import ru.handoff.service.EquipmentModelService;

import java.util.List;

/**
 * Endpoints for browsing the equipment catalog, reading detailed model cards,
 * and administratively creating/updating equipment models.
 */
@RestController
@RequestMapping("/api/v1/equipment-models")
@RequiredArgsConstructor
@Tag(name = "Equipment Models", description = "Каталог моделей оборудования и управление карточками моделей")
public class EquipmentModelController {

    private final EquipmentModelService equipmentModelService;
    private final EquipmentCatalogService equipmentCatalogService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить каталог моделей оборудования с фильтрацией и проверкой доступности",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<EquipmentModelDetailDto> getEquipmentModels(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long taskTypeId,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean includeBlocked,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return equipmentCatalogService.getCatalog(
                categoryId, taskTypeId, startDate, endDate, search, includeBlocked, includeArchived, principal);
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить детальную карточку модели оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentModelDetailDto getEquipmentModelById(
            @PathVariable Long id,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate
    ) {
        return equipmentCatalogService.getModelDetails(id, startDate, endDate);
    }

    @GetMapping("/{id}/availability")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить календарь доступности модели оборудования по дням",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public ModelAvailabilityCalendarDto getEquipmentModelAvailability(
            @PathVariable Long id,
            @RequestParam String from,
            @RequestParam String to
    ) {
        return equipmentCatalogService.getModelAvailability(id, from, to);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Создать модель оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentModelDto createEquipmentModel(@Valid @RequestBody CreateEquipmentModelRequest request) {
        return equipmentModelService.createEquipmentModel(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Обновить модель оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentModelDto updateEquipmentModel(
            @PathVariable Long id,
            @Valid @RequestBody UpdateEquipmentModelRequest request
    ) {
        return equipmentModelService.updateEquipmentModel(id, request);
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Архивировать модель оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentModelDto archiveEquipmentModel(@PathVariable Long id) {
        return equipmentModelService.archiveEquipmentModel(id);
    }

    @PostMapping("/{id}/unarchive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Разархивировать модель оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentModelDto unarchiveEquipmentModel(@PathVariable Long id) {
        return equipmentModelService.unarchiveEquipmentModel(id);
    }
}
