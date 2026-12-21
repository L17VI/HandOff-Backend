package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;

import java.time.Instant;
import java.util.Objects;

/**
 * Calendar event response payload matching section 3.4 of {@code docs/API_SPEC.md}.
 */
public record EventDto(
        Long id,
        String title,
        EventType eventType,
        String venue,
        String description,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant startDate,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant endDate,
        Long createdByUserId,
        @JsonProperty("isArchived")
        boolean isArchived,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant archivedAt
) {

    public static EventDto from(EventEntity entity) {
        Objects.requireNonNull(entity, "event entity must not be null");
        return new EventDto(
                entity.getId(),
                entity.getTitle(),
                entity.getEventType(),
                entity.getVenue(),
                entity.getDescription(),
                entity.getStartDate(),
                entity.getEndDate(),
                entity.getCreatedByUserId(),
                entity.isArchived(),
                entity.getArchivedAt()
        );
    }
}
