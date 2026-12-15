package ru.handoff.dto;

import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;

import java.util.Objects;

/**
 * Assigned physical equipment unit embedded in {@link RequestItemDto}.
 */
public record AssignedUnitDto(
        Long unitId,
        String inventoryNumber,
        OwnerInfo ownerInfo,
        AssignedUnitStorageLocationDto storageLocation
) {

    public static AssignedUnitDto from(EquipmentUnitEntity unit) {
        Objects.requireNonNull(unit, "unit must not be null");
        return new AssignedUnitDto(
                unit.getId(),
                unit.getInventoryNumber(),
                unit.getOwnerInfo(),
                AssignedUnitStorageLocationDto.from(unit.getStorageLocation())
        );
    }
}
