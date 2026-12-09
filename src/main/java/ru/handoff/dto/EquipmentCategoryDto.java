package ru.handoff.dto;

import ru.handoff.entity.EquipmentCategoryEntity;

import java.util.Objects;

/**
 * Equipment category response payload.
 */
public record EquipmentCategoryDto(
        Long id,
        String code,
        String name,
        String description
) {

    public static EquipmentCategoryDto from(EquipmentCategoryEntity entity) {
        Objects.requireNonNull(entity, "category entity must not be null");
        return new EquipmentCategoryDto(
                entity.getId(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription()
        );
    }
}
