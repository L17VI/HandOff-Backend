package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Request payload for {@code POST /api/v1/recommendations}.
 */
public record CreateRecommendationRequest(
        @Positive(message = "Source category id must be positive")
        Long sourceCategoryId,

        @Positive(message = "Source model id must be positive")
        Long sourceModelId,

        @NotNull(message = "Recommended model id must not be null")
        @Positive(message = "Recommended model id must be positive")
        Long recommendedModelId,

        @NotNull(message = "Recommended quantity must not be null")
        @Min(value = 1, message = "Recommended quantity must be at least 1")
        Integer recommendedQuantity,

        @JsonProperty("isMandatoryHint")
        Boolean isMandatoryHint,

        @Size(max = 255, message = "Note must not exceed 255 characters")
        String note
) {
}
