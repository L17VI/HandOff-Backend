package ru.handoff.dto;

import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;

import java.util.Objects;

/**
 * Compact event summary embedded in {@link RequestDetailDto}.
 */
public record RequestEventSummaryDto(
        Long id,
        String title,
        EventType eventType
) {

    public static RequestEventSummaryDto from(EventEntity event) {
        Objects.requireNonNull(event, "event must not be null");
        return new RequestEventSummaryDto(
                event.getId(),
                event.getTitle(),
                event.getEventType()
        );
    }
}
