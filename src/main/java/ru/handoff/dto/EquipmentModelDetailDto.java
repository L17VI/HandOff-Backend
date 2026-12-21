package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.EquipmentModelEntity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Equipment model catalog card and detail payload exposed to authenticated users.
 * Never exposes unit-level {@code boxNumber} or internal storage notes.
 */
public record EquipmentModelDetailDto(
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
        int effectiveMaxBookingDays,
        int effectiveMinAdvanceHours,
        Integer maxBookingDaysOverride,
        Integer minAdvanceHoursOverride,
        List<TaskTypeSummaryDto> allowedTaskTypes,
        boolean bookable,
        String availabilityNote,
        int totalWorkingUnits,
        int availableUnitsCount,
        List<String> storageSectors,
        List<ModelRecommendationDto> recommendations,
        @JsonProperty("isArchived")
        boolean isArchived,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant archivedAt
) {

    public EquipmentModelDetailDto {
        specs = EquipmentModelDtoSupport.copyMapUnmodifiable(specs);
        allowedTaskTypes = allowedTaskTypes == null ? List.of() : List.copyOf(allowedTaskTypes);
        storageSectors = storageSectors == null ? List.of() : List.copyOf(storageSectors);
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
    }

    public static EquipmentModelDetailDto from(
            EquipmentModelEntity entity,
            int effectiveMaxBookingDays,
            int effectiveMinAdvanceHours,
            boolean bookable,
            String availabilityNote,
            int totalWorkingUnits,
            int availableUnitsCount,
            List<String> storageSectors,
            List<ModelRecommendationDto> recommendations
    ) {
        Objects.requireNonNull(entity, "equipmentModel entity must not be null");
        return new EquipmentModelDetailDto(
                entity.getId(),
                entity.getName(),
                entity.getBrand(),
                entity.getModel(),
                CategorySummaryDto.from(entity.getCategory()),
                entity.getPhotoUrl(),
                entity.getSpecs(),
                entity.isBookingBlocked(),
                entity.getBlockReason(),
                effectiveMaxBookingDays,
                effectiveMinAdvanceHours,
                entity.getMaxBookingDaysOverride(),
                entity.getMinAdvanceHoursOverride(),
                EquipmentModelDtoSupport.mapAllowedTaskTypes(entity.getAllowedTaskTypes()),
                bookable,
                availabilityNote,
                totalWorkingUnits,
                availableUnitsCount,
                storageSectors,
                recommendations,
                entity.isArchived(),
                entity.getArchivedAt()
        );
    }
}
