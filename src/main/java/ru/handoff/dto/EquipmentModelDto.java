package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.EquipmentModelEntity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Equipment model response payload returned by administrative create and update operations.
 */
public record EquipmentModelDto(
        Long id,
        String name,
        String brand,
        String model,
        CategorySummaryDto category,
        String photoUrl,
        Map<String, Object> specs,
        @JsonProperty("isBookingBlocked")
        boolean isBookingBlocked,
        String blockReason,
        Integer maxBookingDaysOverride,
        Integer minAdvanceHoursOverride,
        int effectiveMaxBookingDays,
        int effectiveMinAdvanceHours,
        List<TaskTypeSummaryDto> allowedTaskTypes,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt,
        @JsonProperty("isArchived")
        boolean isArchived,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant archivedAt
) {

    public EquipmentModelDto {
        specs = EquipmentModelDtoSupport.copyMapUnmodifiable(specs);
        allowedTaskTypes = allowedTaskTypes == null ? List.of() : List.copyOf(allowedTaskTypes);
    }

    public static EquipmentModelDto from(
            EquipmentModelEntity entity,
            int effectiveMaxBookingDays,
            int effectiveMinAdvanceHours
    ) {
        Objects.requireNonNull(entity, "equipmentModel entity must not be null");
        List<TaskTypeSummaryDto> taskTypes =
                EquipmentModelDtoSupport.mapAllowedTaskTypes(entity.getAllowedTaskTypes());
        return new EquipmentModelDto(
                entity.getId(),
                entity.getName(),
                entity.getBrand(),
                entity.getModel(),
                CategorySummaryDto.from(entity.getCategory()),
                entity.getPhotoUrl(),
                entity.getSpecs(),
                entity.isBookingBlocked(),
                entity.getBlockReason(),
                entity.getMaxBookingDaysOverride(),
                entity.getMinAdvanceHoursOverride(),
                effectiveMaxBookingDays,
                effectiveMinAdvanceHours,
                taskTypes,
                entity.getCreatedAt(),
                entity.isArchived(),
                entity.getArchivedAt()
        );
    }
}
