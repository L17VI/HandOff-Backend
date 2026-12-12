package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.RecommendationSourceType;

import java.time.Instant;
import java.util.Objects;

/**
 * Equipment recommendation ("also borrowed with this") response payload.
 */
public record EquipmentRecommendationDto(
        Long id,
        RecommendationSourceType sourceType,
        Long sourceCategoryId,
        Long sourceModelId,
        Long recommendedModelId,
        String recommendedModelName,
        int recommendedQuantity,
        @JsonProperty("isMandatoryHint")
        boolean isMandatoryHint,
        String note,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt
) {

    public static EquipmentRecommendationDto from(EquipmentRecommendationEntity entity) {
        Objects.requireNonNull(entity, "equipmentRecommendation entity must not be null");
        EquipmentCategoryEntity sourceCategory = entity.getSourceCategory();
        EquipmentModelEntity sourceModel = entity.getSourceModel();
        EquipmentModelEntity recommendedModel = Objects.requireNonNull(
                entity.getRecommendedModel(), "recommendedModel must not be null");

        boolean hasCategory = sourceCategory != null;
        boolean hasModel = sourceModel != null;
        if (hasCategory == hasModel) {
            throw new IllegalStateException(
                    "Recommendation must have exactly one of sourceCategory or sourceModel");
        }

        RecommendationSourceType sourceType = hasModel
                ? RecommendationSourceType.MODEL
                : RecommendationSourceType.CATEGORY;

        return new EquipmentRecommendationDto(
                entity.getId(),
                sourceType,
                hasCategory ? sourceCategory.getId() : null,
                hasModel ? sourceModel.getId() : null,
                recommendedModel.getId(),
                recommendedModel.getName(),
                entity.getRecommendedQuantity(),
                entity.isMandatoryHint(),
                entity.getNote(),
                entity.getCreatedAt()
        );
    }
}
