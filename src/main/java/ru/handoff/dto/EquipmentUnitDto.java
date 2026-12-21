package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;

import java.time.Instant;
import java.util.Objects;

/**
 * Physical equipment unit response payload.
 */
public record EquipmentUnitDto(
        Long id,
        Long modelId,
        String modelName,
        String inventoryNumber,
        String serialNumber,
        OwnerInfo ownerInfo,
        boolean requiresUniversityPass,
        ConditionStatus conditionStatus,
        String conditionNotes,
        StorageLocationDto storageLocation,
        @JsonProperty("isBookingBlocked")
        boolean isBookingBlocked,
        String blockReason,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt,
        @JsonProperty("isArchived")
        boolean isArchived,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant archivedAt
) {

    public static EquipmentUnitDto from(EquipmentUnitEntity entity) {
        Objects.requireNonNull(entity, "equipmentUnit entity must not be null");
        EquipmentModelEntity model = Objects.requireNonNull(
                entity.getModel(), "equipmentUnit model must not be null");
        return new EquipmentUnitDto(
                entity.getId(),
                model.getId(),
                model.getName(),
                entity.getInventoryNumber(),
                entity.getSerialNumber(),
                entity.getOwnerInfo(),
                entity.isRequiresUniversityPass(),
                entity.getConditionStatus(),
                entity.getConditionNotes(),
                StorageLocationDto.from(entity.getStorageLocation()),
                entity.isBookingBlocked(),
                entity.getBlockReason(),
                entity.getCreatedAt(),
                entity.isArchived(),
                entity.getArchivedAt()
        );
    }
}
