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
import ru.handoff.dto.StorageLocationDto;
import ru.handoff.dto.StorageLocationRequest;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.service.StorageLocationService;

import java.util.List;

/**
 * Endpoints for storage locations directory and management.
 */
@RestController
@RequestMapping("/api/v1/storage-locations")
@RequiredArgsConstructor
@Tag(name = "Storage Locations", description = "Справочник мест хранения оборудования")
public class StorageLocationController {

    private final StorageLocationService storageLocationService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Получить список мест хранения с опциональной фильтрацией",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<StorageLocationDto> getStorageLocations(
            @RequestParam(required = false) StorageLocationType locationType,
            @RequestParam(required = false) String building,
            @RequestParam(required = false) String room,
            @RequestParam(defaultValue = "false") boolean includeArchived
    ) {
        return storageLocationService.getStorageLocations(locationType, building, room, includeArchived);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Создать место хранения",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public StorageLocationDto createStorageLocation(@Valid @RequestBody StorageLocationRequest request) {
        return storageLocationService.createStorageLocation(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Обновить место хранения",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public StorageLocationDto updateStorageLocation(
            @PathVariable Long id,
            @Valid @RequestBody StorageLocationRequest request
    ) {
        return storageLocationService.updateStorageLocation(id, request);
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Архивировать место хранения",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public StorageLocationDto archiveStorageLocation(@PathVariable Long id) {
        return storageLocationService.archiveStorageLocation(id);
    }

    @PostMapping("/{id}/unarchive")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Разархивировать место хранения",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public StorageLocationDto unarchiveStorageLocation(@PathVariable Long id) {
        return storageLocationService.unarchiveStorageLocation(id);
    }
}
