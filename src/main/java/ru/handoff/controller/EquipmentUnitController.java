package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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
import ru.handoff.dto.CreateEquipmentUnitRequest;
import ru.handoff.dto.EquipmentUnitDto;
import ru.handoff.dto.UpdateEquipmentUnitRequest;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.service.EquipmentUnitService;

import java.util.List;

/**
 * Endpoints for listing, creating, updating, and decommissioning physical equipment units.
 */
@RestController
@RequestMapping("/api/v1/equipment-units")
@RequiredArgsConstructor
@Tag(name = "Equipment Units", description = "Управление физическими экземплярами оборудования")
public class EquipmentUnitController {

    private final EquipmentUnitService equipmentUnitService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR', 'EVENT_CURATOR')")
    @Operation(
            summary = "Получить список физических экземпляров с фильтрацией и проверкой занятости на даты",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<EquipmentUnitDto> getEquipmentUnits(
            @RequestParam(required = false) Long modelId,
            @RequestParam(required = false) ConditionStatus conditionStatus,
            @RequestParam(required = false) OwnerInfo ownerInfo,
            @RequestParam(required = false) Long storageLocationId,
            @RequestParam(required = false) String freeFrom,
            @RequestParam(required = false) String freeTo,
            @RequestParam(defaultValue = "false") boolean includeArchived
    ) {
        return equipmentUnitService.getEquipmentUnits(
                modelId, conditionStatus, ownerInfo, storageLocationId, freeFrom, freeTo, includeArchived);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Создать физический экземпляр оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentUnitDto createEquipmentUnit(@Valid @RequestBody CreateEquipmentUnitRequest request) {
        return equipmentUnitService.createEquipmentUnit(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Обновить, списать или заблокировать физический экземпляр оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentUnitDto updateEquipmentUnit(
            @PathVariable Long id,
            @Valid @RequestBody UpdateEquipmentUnitRequest request
    ) {
        return equipmentUnitService.updateEquipmentUnit(id, request);
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Архивировать физический экземпляр оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentUnitDto archiveEquipmentUnit(@PathVariable Long id) {
        return equipmentUnitService.archiveEquipmentUnit(id);
    }

    @PostMapping("/{id}/unarchive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Разархивировать физический экземпляр оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentUnitDto unarchiveEquipmentUnit(@PathVariable Long id) {
        return equipmentUnitService.unarchiveEquipmentUnit(id);
    }
}
