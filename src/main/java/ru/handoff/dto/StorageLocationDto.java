package ru.handoff.dto;

import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;

import java.util.Objects;

/**
 * Storage location response payload.
 */
public record StorageLocationDto(
        Long id,
        StorageLocationType locationType,
        String building,
        String room,
        String sector,
        String boxNumber,
        String notes
) {

    public static StorageLocationDto from(StorageLocationEntity entity) {
        Objects.requireNonNull(entity, "storageLocation entity must not be null");
        return new StorageLocationDto(
                entity.getId(),
                entity.getLocationType(),
                entity.getBuilding(),
                entity.getRoom(),
                entity.getSector(),
                entity.getBoxNumber(),
                entity.getNotes()
        );
    }
}
