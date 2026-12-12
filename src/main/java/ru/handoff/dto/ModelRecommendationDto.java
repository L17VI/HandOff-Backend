package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.RecommendationSourceType;

import java.util.Objects;

/**
 * Compact recommendation item embedded in {@link EquipmentModelDetailDto}.
 */
public record ModelRecommendationDto(
        Long id,
        RecommendationSourceType sourceType,
        Long recommendedModelId,
        String recommendedModelName,
        int recommendedQuantity,
        @JsonProperty("isMandatoryHint")
        boolean isMandatoryHint,
        String note
) {

    public static ModelRecommendationDto from(EquipmentRecommendationEntity entity) {
        RecommendationSourceType sourceType = EquipmentRecommendationDto.resolveSourceType(entity);
        EquipmentModelEntity recommendedModel = Objects.requireNonNull(
                entity.getRecommendedModel(), "recommendedModel must not be null");
        return new ModelRecommendationDto(
                entity.getId(),
                sourceType,
                recommendedModel.getId(),
                recommendedModel.getName(),
                entity.getRecommendedQuantity(),
                entity.isMandatoryHint(),
                entity.getNote()
        );
    }
}
