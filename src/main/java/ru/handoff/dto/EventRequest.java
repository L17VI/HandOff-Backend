package ru.handoff.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ru.handoff.entity.EventType;

/**
 * Request payload for {@code POST /api/v1/events} and {@code PUT /api/v1/events/{id}}.
 */
public record EventRequest(
        @NotBlank(message = "Title must not be blank")
        @Size(max = 255, message = "Title must not exceed 255 characters")
        String title,

        @NotNull(message = "Event type must not be null")
        EventType eventType,

        @Size(max = 255, message = "Venue must not exceed 255 characters")
        String venue,

        String description,

        @NotBlank(message = "Start date must not be blank")
        @Schema(type = "string", format = "date-time", example = "2026-12-10T09:00:00Z")
        String startDate,

        @NotBlank(message = "End date must not be blank")
        @Schema(type = "string", format = "date-time", example = "2026-12-10T18:00:00Z")
        String endDate
) {
}
