package ru.handoff.dto;

import ru.handoff.entity.EquipmentCategoryEntity;

import java.util.Objects;

/**
 * Compact equipment category representation embedded in equipment model payloads.
 */
public record CategorySummaryDto(
        Long id,
        String code,
        String name
) {

    public static CategorySummaryDto from(EquipmentCategoryEntity entity) {
        Objects.requireNonNull(entity, "category entity must not be null");
        return new CategorySummaryDto(
                entity.getId(),
                entity.getCode(),
                entity.getName()
        );
    }
}
