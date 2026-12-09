package ru.handoff.dto;

import ru.handoff.entity.TaskTypeEntity;

import java.util.Objects;

/**
 * Task type response payload.
 */
public record TaskTypeDto(
        Long id,
        String code,
        String name,
        String description
) {

    public static TaskTypeDto from(TaskTypeEntity entity) {
        Objects.requireNonNull(entity, "taskType entity must not be null");
        return new TaskTypeDto(
                entity.getId(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription()
        );
    }
}
