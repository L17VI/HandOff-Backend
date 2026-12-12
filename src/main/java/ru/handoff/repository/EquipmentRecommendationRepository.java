package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.EquipmentRecommendationEntity;

import java.util.Collection;
import java.util.List;

/**
 * Spring Data repository for {@link EquipmentRecommendationEntity}.
 */
public interface EquipmentRecommendationRepository extends JpaRepository<EquipmentRecommendationEntity, Long> {

    boolean existsBySourceCategoryIdAndRecommendedModelId(Long sourceCategoryId, Long recommendedModelId);

    boolean existsBySourceModelIdAndRecommendedModelId(Long sourceModelId, Long recommendedModelId);

    /**
     * Batch-loads recommendations bound either to any of {@code modelIds} or to any of {@code categoryIds}.
     */
    @Query("""
            SELECT r
            FROM EquipmentRecommendationEntity r
            JOIN FETCH r.recommendedModel
            LEFT JOIN FETCH r.sourceCategory
            LEFT JOIN FETCH r.sourceModel
            WHERE r.sourceModel.id IN :modelIds
               OR r.sourceCategory.id IN :categoryIds
            ORDER BY r.id ASC
            """)
    List<EquipmentRecommendationEntity> findMatchingWithDetails(
            @Param("modelIds") Collection<Long> modelIds,
            @Param("categoryIds") Collection<Long> categoryIds
    );
}
