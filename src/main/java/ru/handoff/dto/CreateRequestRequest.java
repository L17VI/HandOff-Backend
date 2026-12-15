package ru.handoff.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import ru.handoff.entity.UsageLocationType;

import java.util.List;

/**
 * Request payload for {@code POST /api/v1/requests}.
 */
public record CreateRequestRequest(
        @Positive(message = "Event id must be positive")
        Long eventId,

        @Positive(message = "Task type id must be positive")
        Long taskTypeId,

        @NotBlank(message = "Purpose must not be blank")
        @Size(max = 2000, message = "Purpose must not exceed 2000 characters")
        String purpose,

        @NotBlank(message = "Usage location must not be blank")
        @Size(max = 500, message = "Usage location must not exceed 500 characters")
        String usageLocation,

        @Size(max = 150, message = "Usage building must not exceed 150 characters")
        String usageBuilding,

        UsageLocationType usageLocationType,

        @NotBlank(message = "Start date must not be blank")
        String startDate,

        @NotBlank(message = "End date must not be blank")
        String endDate,

        @NotEmpty(message = "Items must not be empty")
        List<@NotNull(message = "Item must not be null") @Valid CreateRequestItemRequest> items
) {
}
