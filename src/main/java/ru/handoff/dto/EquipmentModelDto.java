package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.TaskTypeEntity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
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
        Instant createdAt
) {

    public EquipmentModelDto {
        specs = copyMapUnmodifiable(specs);
        allowedTaskTypes = allowedTaskTypes == null ? List.of() : List.copyOf(allowedTaskTypes);
    }

    public static EquipmentModelDto from(
            EquipmentModelEntity entity,
            int effectiveMaxBookingDays,
            int effectiveMinAdvanceHours
    ) {
        Objects.requireNonNull(entity, "equipmentModel entity must not be null");
        List<TaskTypeSummaryDto> taskTypes = entity.getAllowedTaskTypes() == null
                ? List.of()
                : entity.getAllowedTaskTypes().stream()
                        .sorted(Comparator.comparing(
                                TaskTypeEntity::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .map(TaskTypeSummaryDto::from)
                        .toList();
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
                entity.getCreatedAt()
        );
    }

    private static Map<String, Object> copyMapUnmodifiable(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                copy.put(String.valueOf(entry.getKey()), copyValueUnmodifiable(entry.getValue()));
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Object copyValueUnmodifiable(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> nestedMap) {
            return copyMapUnmodifiable(nestedMap);
        }
        if (value instanceof List<?> nestedList) {
            List<Object> copy = new ArrayList<>(nestedList.size());
            for (Object item : nestedList) {
                copy.add(copyValueUnmodifiable(item));
            }
            return Collections.unmodifiableList(copy);
        }
        return value;
    }
}
