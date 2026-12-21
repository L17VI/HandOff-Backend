package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;

import java.time.Instant;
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
        String notes,
        @JsonProperty("isArchived")
        boolean isArchived,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant archivedAt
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
                entity.getNotes(),
                entity.isArchived(),
                entity.getArchivedAt()
        );
    }
}
