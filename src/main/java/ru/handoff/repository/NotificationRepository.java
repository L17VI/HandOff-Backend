package ru.handoff.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.dto.NotificationDto;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;

import java.time.Instant;
import java.util.List;

/**
 * Spring Data repository for {@link NotificationEntity}.
 */
public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    List<NotificationEntity> findByRequestIdOrderByIdAsc(Long requestId);

    boolean existsByUserIdAndRequestIdAndNotificationTypeAndTitleAndMessage(
            Long userId,
            Long requestId,
            NotificationType notificationType,
            String title,
            String message
    );

    @Query(
            value = """
                    SELECT new ru.handoff.dto.NotificationDto(
                        n.id,
                        r.id,
                        n.notificationType,
                        n.title,
                        n.message,
                        n.isRead,
                        n.readAt,
                        n.createdAt
                    )
                    FROM NotificationEntity n
                    LEFT JOIN n.request r
                    WHERE n.user.id = :userId
                    ORDER BY n.createdAt DESC, n.id DESC
                    """,
            countQuery = "SELECT COUNT(n) FROM NotificationEntity n WHERE n.user.id = :userId"
    )
    Page<NotificationDto> findPageByUserId(@Param("userId") Long userId, Pageable pageable);

    @Query(
            value = """
                    SELECT new ru.handoff.dto.NotificationDto(
                        n.id,
                        r.id,
                        n.notificationType,
                        n.title,
                        n.message,
                        n.isRead,
                        n.readAt,
                        n.createdAt
                    )
                    FROM NotificationEntity n
                    LEFT JOIN n.request r
                    WHERE n.user.id = :userId AND n.isRead = false
                    ORDER BY n.createdAt DESC, n.id DESC
                    """,
            countQuery = "SELECT COUNT(n) FROM NotificationEntity n WHERE n.user.id = :userId AND n.isRead = false"
    )
    Page<NotificationDto> findUnreadPageByUserId(@Param("userId") Long userId, Pageable pageable);

    long countByUserIdAndIsReadFalse(Long userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE NotificationEntity n
            SET n.isRead = true, n.readAt = :readAt
            WHERE n.user.id = :userId AND n.isRead = false
            """)
    int markAllUnreadAsRead(@Param("userId") Long userId, @Param("readAt") Instant readAt);
}
