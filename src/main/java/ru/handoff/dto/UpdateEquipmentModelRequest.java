package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Request payload for {@code PUT /api/v1/equipment-models/{id}}.
 */
public record UpdateEquipmentModelRequest(
        @NotBlank(message = "Name must not be blank")
        @Size(max = 255, message = "Name must not exceed 255 characters")
        String name,

        @Size(max = 100, message = "Brand must not exceed 100 characters")
        String brand,

        @Size(max = 150, message = "Model must not exceed 150 characters")
        String model,

        @NotNull(message = "Category id must not be null")
        @Positive(message = "Category id must be positive")
        Long categoryId,

        @Size(max = 500, message = "Photo URL must not exceed 500 characters")
        String photoUrl,

        Map<String, Object> specs,

        @Min(value = 1, message = "Max booking days override must be at least 1")
        Integer maxBookingDaysOverride,

        @Min(value = 0, message = "Min advance hours override must be at least 0")
        Integer minAdvanceHoursOverride,

        List<Long> allowedTaskTypeIds,

        @NotNull(message = "isBookingBlocked must not be null")
        @JsonProperty("isBookingBlocked")
        Boolean isBookingBlocked,

        String blockReason
) {
}
