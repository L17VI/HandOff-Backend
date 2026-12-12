package ru.handoff.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.EquipmentModelEntity;

import java.util.Optional;

/**
 * Spring Data repository for {@link EquipmentModelEntity}.
 */
public interface EquipmentModelRepository extends JpaRepository<EquipmentModelEntity, Long> {

    @EntityGraph(attributePaths = {"category", "allowedTaskTypes"})
    Optional<EquipmentModelEntity> findWithDetailsById(Long id);
}
