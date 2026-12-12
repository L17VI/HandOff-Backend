package ru.handoff.dto;

import ru.handoff.entity.TaskTypeEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared package-private helpers for defensively copying equipment model specs
 * and sorting allowed task type summaries across model DTOs.
 */
final class EquipmentModelDtoSupport {

    private EquipmentModelDtoSupport() {
    }

    static List<TaskTypeSummaryDto> mapAllowedTaskTypes(Collection<TaskTypeEntity> allowedTaskTypes) {
        if (allowedTaskTypes == null || allowedTaskTypes.isEmpty()) {
            return List.of();
        }
        return allowedTaskTypes.stream()
                .sorted(Comparator.comparing(
                        TaskTypeEntity::getId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(TaskTypeSummaryDto::from)
                .toList();
    }

    static Map<String, Object> copyMapUnmodifiable(Map<?, ?> source) {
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
