package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.EquipmentRecommendationEntity;

/**
 * Spring Data repository for {@link EquipmentRecommendationEntity}.
 */
public interface EquipmentRecommendationRepository extends JpaRepository<EquipmentRecommendationEntity, Long> {

    boolean existsBySourceCategoryIdAndRecommendedModelId(Long sourceCategoryId, Long recommendedModelId);

    boolean existsBySourceModelIdAndRecommendedModelId(Long sourceModelId, Long recommendedModelId);
}
