package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.NotificationEntity;

import java.util.List;

/**
 * Spring Data repository for {@link NotificationEntity}.
 */
public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    List<NotificationEntity> findByRequestIdOrderByIdAsc(Long requestId);
}
