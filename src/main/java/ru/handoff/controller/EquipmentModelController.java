package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.CreateEquipmentModelRequest;
import ru.handoff.dto.EquipmentModelDto;
import ru.handoff.dto.UpdateEquipmentModelRequest;
import ru.handoff.service.EquipmentModelService;

/**
 * Administrative endpoints for creating and updating equipment model catalog cards.
 */
@RestController
@RequestMapping("/api/v1/equipment-models")
@RequiredArgsConstructor
@Tag(name = "Equipment Models", description = "Управление карточками моделей оборудования")
public class EquipmentModelController {

    private final EquipmentModelService equipmentModelService;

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
}
