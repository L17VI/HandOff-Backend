package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.MarkAllNotificationsReadResponse;
import ru.handoff.dto.NotificationDto;
import ru.handoff.dto.NotificationPageDto;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.NotificationRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Business logic for reading and acknowledging the authenticated user's web notifications.
 */
@Slf4j
@Service
public class NotificationService {

    static final int MIN_PAGE_SIZE = 1;
    static final int MAX_PAGE_SIZE = 100;

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    @Autowired
    public NotificationService(NotificationRepository notificationRepository) {
        this(notificationRepository, Clock.systemUTC());
    }

    NotificationService(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = Objects.requireNonNull(
                notificationRepository, "notificationRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Returns a bounded, newest-first page of notifications owned strictly by {@code currentUserId}
     * together with the user's total unread count.
     */
    @Transactional(readOnly = true)
    public NotificationPageDto getNotifications(Long currentUserId, boolean unreadOnly, int page, int size) {
        requireAuthenticatedUserId(currentUserId);
        validatePagination(page, size);

        PageRequest pageable = PageRequest.of(page, size);
        Page<NotificationDto> resultPage = unreadOnly
                ? notificationRepository.findUnreadPageByUserId(currentUserId, pageable)
                : notificationRepository.findPageByUserId(currentUserId, pageable);
        long unreadCount = notificationRepository.countByUserIdAndIsReadFalse(currentUserId);

        return new NotificationPageDto(
                resultPage.getContent(),
                resultPage.getNumber(),
                resultPage.getSize(),
                resultPage.getTotalElements(),
                resultPage.getTotalPages(),
                unreadCount
        );
    }

    /**
     * Marks a single notification owned by {@code currentUserId} as read.
     * Enforces strict owner-only access (even {@code ADMIN}/{@code CURATOR} cannot mark another user's notification)
     * and preserves the original {@code readAt} timestamp on repeated calls.
     */
    @Transactional
    public NotificationDto markAsRead(Long notificationId, Long currentUserId) {
        requireAuthenticatedUserId(currentUserId);
        if (notificationId == null) {
            throw new BadRequestException("Notification id must not be null");
        }

        NotificationEntity notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));

        Long ownerId = notification.getUser() != null ? notification.getUser().getId() : null;
        if (!currentUserId.equals(ownerId)) {
            log.warn("Access denied: user {} attempted to mark notification {} as read", currentUserId, notificationId);
            throw new ForbiddenException("You do not have permission to access this notification");
        }

        if (notification.isRead() && notification.getReadAt() != null) {
            return toDto(notification);
        }

        Instant now = nowMicros();
        notification.setRead(true);
        notification.setReadAt(now);
        NotificationEntity saved = notificationRepository.save(notification);
        return toDto(saved);
    }

    /**
     * Marks all unread notifications belonging to {@code currentUserId} as read with a single timestamp.
     */
    @Transactional
    public MarkAllNotificationsReadResponse markAllAsRead(Long currentUserId) {
        requireAuthenticatedUserId(currentUserId);
        Instant now = nowMicros();
        int updatedCount = notificationRepository.markAllUnreadAsRead(currentUserId, now);
        return new MarkAllNotificationsReadResponse(updatedCount, now);
    }

    private Instant nowMicros() {
        return Objects.requireNonNull(clock.instant(), "clock instant must not be null")
                .truncatedTo(ChronoUnit.MICROS);
    }

    private static void requireAuthenticatedUserId(Long currentUserId) {
        if (currentUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("Parameter 'page' must be greater than or equal to 0");
        }
        if (size < MIN_PAGE_SIZE || size > MAX_PAGE_SIZE) {
            throw new BadRequestException(
                    "Parameter 'size' must be between " + MIN_PAGE_SIZE + " and " + MAX_PAGE_SIZE);
        }
    }

    private static NotificationDto toDto(NotificationEntity notification) {
        Long requestId = notification.getRequest() != null ? notification.getRequest().getId() : null;
        return new NotificationDto(
                notification.getId(),
                requestId,
                notification.getNotificationType(),
                notification.getTitle(),
                notification.getMessage(),
                notification.isRead(),
                notification.getReadAt(),
                notification.getCreatedAt()
        );
    }
}
