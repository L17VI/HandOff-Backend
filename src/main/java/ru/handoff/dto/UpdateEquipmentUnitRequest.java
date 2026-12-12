package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.OwnerInfo;

/**
 * Request payload for {@code PUT /api/v1/equipment-units/{id}}.
 */
public record UpdateEquipmentUnitRequest(
        @NotNull(message = "Model id must not be null")
        @Positive(message = "Model id must be positive")
        Long modelId,

        @NotBlank(message = "Inventory number must not be blank")
        @Size(max = 100, message = "Inventory number must not exceed 100 characters")
        String inventoryNumber,

        @Size(max = 150, message = "Serial number must not exceed 150 characters")
        String serialNumber,

        @NotNull(message = "Owner info must not be null")
        OwnerInfo ownerInfo,

        @NotNull(message = "requiresUniversityPass must not be null")
        Boolean requiresUniversityPass,

        @NotNull(message = "Condition status must not be null")
        ConditionStatus conditionStatus,

        String conditionNotes,

        @NotNull(message = "Storage location id must not be null")
        @Positive(message = "Storage location id must be positive")
        Long storageLocationId,

        @NotNull(message = "isBookingBlocked must not be null")
        @JsonProperty("isBookingBlocked")
        Boolean isBookingBlocked,

        String blockReason
) {
}
