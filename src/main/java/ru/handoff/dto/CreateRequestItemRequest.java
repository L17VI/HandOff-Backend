package ru.handoff.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Single equipment model item inside {@link CreateRequestRequest}.
 */
public record CreateRequestItemRequest(
        @NotNull(message = "Model id must not be null")
        @Positive(message = "Model id must be positive")
        Long modelId,

        @NotNull(message = "Quantity must not be null")
        @Min(value = 1, message = "Quantity must be at least 1")
        Integer quantity
) {
}
