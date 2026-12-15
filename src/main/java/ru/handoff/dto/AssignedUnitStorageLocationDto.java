package ru.handoff.dto;

import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;

import java.util.Objects;

/**
 * Storage address payload (including {@code boxNumber}) exposed inside {@link AssignedUnitDto}
 * once a booking request reaches {@code APPROVED} or later lifecycle states.
 */
public record AssignedUnitStorageLocationDto(
        StorageLocationType locationType,
        String building,
        String room,
        String sector,
        String boxNumber
) {

    public static AssignedUnitStorageLocationDto from(StorageLocationEntity location) {
        Objects.requireNonNull(location, "storageLocation must not be null");
        return new AssignedUnitStorageLocationDto(
                location.getLocationType(),
                location.getBuilding(),
                location.getRoom(),
                location.getSector(),
                location.getBoxNumber()
        );
    }
}
