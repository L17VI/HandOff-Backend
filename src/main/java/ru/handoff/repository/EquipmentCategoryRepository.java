package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.EquipmentCategoryEntity;

import java.util.List;

/**
 * Spring Data repository for {@link EquipmentCategoryEntity}.
 */
public interface EquipmentCategoryRepository extends JpaRepository<EquipmentCategoryEntity, Long> {

    List<EquipmentCategoryEntity> findAllByOrderByIdAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
