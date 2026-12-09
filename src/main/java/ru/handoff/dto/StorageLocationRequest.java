package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ru.handoff.entity.StorageLocationType;

/**
 * Request payload for {@code POST /api/v1/storage-locations} and {@code PUT /api/v1/storage-locations/{id}}.
 */
public record StorageLocationRequest(
        @NotNull(message = "Location type must not be null")
        StorageLocationType locationType,

        @Size(max = 150, message = "Building must not exceed 150 characters")
        String building,

        @NotBlank(message = "Room must not be blank")
        @Size(max = 100, message = "Room must not exceed 100 characters")
        String room,

        @Size(max = 100, message = "Sector must not exceed 100 characters")
        String sector,

        @Size(max = 100, message = "Box number must not exceed 100 characters")
        String boxNumber,

        String notes
) {
}
