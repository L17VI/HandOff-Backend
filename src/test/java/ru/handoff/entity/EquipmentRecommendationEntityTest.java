package ru.handoff.entity;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import ru.handoff.dto.EquipmentRecommendationDto;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

class EquipmentRecommendationEntityTest {

    @Test
    void equalityAndToStringShouldFollowEntityContractWithoutTouchingLazyRelations() {
        EquipmentCategoryEntity lazyCategory = Mockito.mock(EquipmentCategoryEntity.class);
        EquipmentModelEntity lazySourceModel = Mockito.mock(EquipmentModelEntity.class);
        EquipmentModelEntity lazyRecommendedModel = Mockito.mock(EquipmentModelEntity.class);

        EquipmentRecommendationEntity first = new EquipmentRecommendationEntity();
        first.setId(5L);
        first.setRecommendedQuantity(2);
        first.setMandatoryHint(true);
        first.setSourceCategory(lazyCategory);
        first.setSourceModel(lazySourceModel);
        first.setRecommendedModel(lazyRecommendedModel);

        EquipmentRecommendationEntity second = new EquipmentRecommendationEntity();
        second.setId(5L);
        second.setRecommendedQuantity(9);

        EquipmentRecommendationEntity different = new EquipmentRecommendationEntity();
        different.setId(6L);

        EquipmentRecommendationEntity transientEntity = new EquipmentRecommendationEntity();

        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first).isNotEqualTo(transientEntity);
        assertThat(transientEntity).isNotEqualTo(new EquipmentRecommendationEntity());
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("5");

        String text = first.toString();
        assertThat(text)
                .contains("id=5")
                .contains("recommendedQuantity=2")
                .contains("isMandatoryHint=true")
                .doesNotContain("sourceCategory=")
                .doesNotContain("sourceModel=")
                .doesNotContain("recommendedModel=");

        verifyNoInteractions(lazyCategory, lazySourceModel, lazyRecommendedModel);
    }

    @Test
    void prePersistAndDtoMappingShouldHandleCategoryAndModelSources() {
        EquipmentRecommendationEntity rec = new EquipmentRecommendationEntity();
        rec.onCreate();
        assertThat(rec.getCreatedAt()).isNotNull();

        Instant fixed = Instant.parse("2026-12-10T11:00:00Z");
        rec.setCreatedAt(fixed);
        rec.onCreate();
        assertThat(rec.getCreatedAt()).isEqualTo(fixed);

        EquipmentCategoryEntity category = new EquipmentCategoryEntity();
        category.setId(1L);

        EquipmentModelEntity sourceModel = new EquipmentModelEntity();
        sourceModel.setId(12L);

        EquipmentModelEntity recommended = new EquipmentModelEntity();
        recommended.setId(45L);
        recommended.setName("Кабель HDMI 5м");

        rec.setId(7L);
        rec.setSourceCategory(category);
        rec.setSourceModel(null);
        rec.setRecommendedModel(recommended);
        rec.setRecommendedQuantity(1);
        rec.setMandatoryHint(true);
        rec.setNote("Для подключения");

        EquipmentRecommendationDto categoryDto = EquipmentRecommendationDto.from(rec);
        assertThat(categoryDto.sourceType()).isEqualTo(RecommendationSourceType.CATEGORY);
        assertThat(categoryDto.sourceCategoryId()).isEqualTo(1L);
        assertThat(categoryDto.sourceModelId()).isNull();
        assertThat(categoryDto.recommendedModelId()).isEqualTo(45L);
        assertThat(categoryDto.recommendedModelName()).isEqualTo("Кабель HDMI 5м");
        assertThat(categoryDto.isMandatoryHint()).isTrue();

        rec.setSourceCategory(null);
        rec.setSourceModel(sourceModel);
        EquipmentRecommendationDto modelDto = EquipmentRecommendationDto.from(rec);
        assertThat(modelDto.sourceType()).isEqualTo(RecommendationSourceType.MODEL);
        assertThat(modelDto.sourceCategoryId()).isNull();
        assertThat(modelDto.sourceModelId()).isEqualTo(12L);

        rec.setSourceCategory(category);
        assertThatThrownBy(() -> EquipmentRecommendationDto.from(rec))
                .isInstanceOf(IllegalStateException.class);
    }
}
