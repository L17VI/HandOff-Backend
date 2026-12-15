package ru.handoff.dto;

import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.RequestItemEntity;

import java.util.List;
import java.util.Objects;

/**
 * Request line item payload embedded in {@link RequestDetailDto}.
 */
public record RequestItemDto(
        Long id,
        Long modelId,
        String modelName,
        int quantity,
        List<AssignedUnitDto> assignedUnits
) {

    public RequestItemDto {
        assignedUnits = assignedUnits == null ? List.of() : List.copyOf(assignedUnits);
    }

    public static RequestItemDto from(RequestItemEntity item, List<AssignedUnitDto> assignedUnits) {
        Objects.requireNonNull(item, "requestItem must not be null");
        EquipmentModelEntity model = Objects.requireNonNull(item.getModel(), "requestItem model must not be null");
        return new RequestItemDto(
                item.getId(),
                model.getId(),
                model.getName(),
                item.getQuantity(),
                assignedUnits
        );
    }
}
