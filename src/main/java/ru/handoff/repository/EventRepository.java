package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import ru.handoff.entity.EventEntity;

/**
 * Spring Data repository for {@link EventEntity} with dynamic Criteria filtering.
 */
public interface EventRepository
        extends JpaRepository<EventEntity, Long>, JpaSpecificationExecutor<EventEntity> {
}
