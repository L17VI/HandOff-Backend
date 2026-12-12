package ru.handoff.repository;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import ru.handoff.entity.EquipmentModelEntity;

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
}
