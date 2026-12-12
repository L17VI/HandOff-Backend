package ru.handoff.dto;

import ru.handoff.entity.TaskTypeEntity;

import java.util.Objects;

/**
 * Compact task type representation embedded in equipment model payloads.
 */
public record TaskTypeSummaryDto(
        Long id,
        String code,
        String name
) {

    public static TaskTypeSummaryDto from(TaskTypeEntity entity) {
        Objects.requireNonNull(entity, "taskType entity must not be null");
        return new TaskTypeSummaryDto(
                entity.getId(),
                entity.getCode(),
                entity.getName()
        );
    }
}
