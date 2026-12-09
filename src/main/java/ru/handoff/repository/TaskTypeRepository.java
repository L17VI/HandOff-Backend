package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.TaskTypeEntity;

import java.util.List;

/**
 * Spring Data repository for {@link TaskTypeEntity}.
 */
public interface TaskTypeRepository extends JpaRepository<TaskTypeEntity, Long> {

    List<TaskTypeEntity> findAllByOrderByIdAsc();
}
