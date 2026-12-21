package ru.handoff.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.EquipmentModelEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link EquipmentModelEntity} with specification filtering
 * and eager category/task-type loading.
 */
public interface EquipmentModelRepository
        extends JpaRepository<EquipmentModelEntity, Long>, JpaSpecificationExecutor<EquipmentModelEntity> {

    @Override
    @EntityGraph(attributePaths = {"category", "allowedTaskTypes"})
    List<EquipmentModelEntity> findAll(Specification<EquipmentModelEntity> spec, Sort sort);

    @EntityGraph(attributePaths = {"category", "allowedTaskTypes"})
    Optional<EquipmentModelEntity> findWithDetailsById(Long id);

    boolean existsByCategoryId(Long categoryId);

    boolean existsByAllowedTaskTypesId(Long taskTypeId);

    /**
     * Acquires row-level {@code FOR UPDATE} locks on requested models in deterministic ascending ID order
     * to prevent concurrent double-booking and deadlocks during request creation.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM EquipmentModelEntity m WHERE m.id IN :ids ORDER BY m.id ASC")
    List<EquipmentModelEntity> lockAllByIdInOrderByIdAsc(@Param("ids") Collection<Long> ids);

    /**
     * Batch-loads {@code (modelId, taskTypeId)} restriction pairs without outer-joining on locked model rows.
     */
    @Query("""
            SELECT new ru.handoff.repository.ModelAllowedTaskTypePair(m.id, tt.id)
            FROM EquipmentModelEntity m
            JOIN m.allowedTaskTypes tt
            WHERE m.id IN :modelIds
            """)
    List<ModelAllowedTaskTypePair> findAllowedTaskTypePairsByModelIds(@Param("modelIds") Collection<Long> modelIds);
}
