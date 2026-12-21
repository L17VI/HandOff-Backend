package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.handoff.dto.NotificationDto;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.UserEntity;
import ru.handoff.repository.NotificationRepository;
import ru.handoff.repository.UserRoleRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared notification dispatcher creating persistent web notifications for request lifecycle events.
 */
@Service
public class NotificationDispatchService {

    private static final int MAX_TITLE_LENGTH = 255;

    private final UserRoleRepository userRoleRepository;
    private final NotificationRepository notificationRepository;
    private final EmailNotificationService emailNotificationService;
    private final NotificationSseService notificationSseService;
    private final Clock clock;

    @Autowired
    public NotificationDispatchService(
            UserRoleRepository userRoleRepository,
            NotificationRepository notificationRepository,
            EmailNotificationService emailNotificationService,
            NotificationSseService notificationSseService
    ) {
        this(
                userRoleRepository,
                notificationRepository,
                emailNotificationService,
                notificationSseService,
                Clock.systemUTC()
        );
    }

    NotificationDispatchService(
            UserRoleRepository userRoleRepository,
            NotificationRepository notificationRepository,
            Clock clock
    ) {
        this(userRoleRepository, notificationRepository, null, null, clock);
    }

    NotificationDispatchService(
            UserRoleRepository userRoleRepository,
            NotificationRepository notificationRepository,
            EmailNotificationService emailNotificationService,
            Clock clock
    ) {
        this(userRoleRepository, notificationRepository, emailNotificationService, null, clock);
    }

    NotificationDispatchService(
            UserRoleRepository userRoleRepository,
            NotificationRepository notificationRepository,
            EmailNotificationService emailNotificationService,
            NotificationSseService notificationSseService,
            Clock clock
    ) {
        this.userRoleRepository = Objects.requireNonNull(userRoleRepository, "userRoleRepository must not be null");
        this.notificationRepository = Objects.requireNonNull(
                notificationRepository, "notificationRepository must not be null");
        this.emailNotificationService = emailNotificationService;
        this.notificationSseService = notificationSseService;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Dispatches {@code NEW_REQUEST} notifications for a {@code PENDING} request to all active
     * {@code ADMIN}, {@code CURATOR}, and matching {@code EVENT_CURATOR} recipients without duplicates.
     */
    @Transactional
    public void dispatchNewRequestNotifications(RequestEntity request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.getStatus() != RequestStatus.PENDING) {
            return;
        }

        Instant now = clock.instant();
        Long eventId = request.getEvent() != null ? request.getEvent().getId() : null;
        List<UserEntity> rawRecipients =
                userRoleRepository.findActiveNewRequestNotificationRecipients(eventId, now);

        Map<Long, UserEntity> uniqueRecipients = new LinkedHashMap<>();
        for (UserEntity recipient : rawRecipients) {
            if (recipient != null && recipient.getId() != null && recipient.isActive()) {
                uniqueRecipients.putIfAbsent(recipient.getId(), recipient);
            }
        }
        if (uniqueRecipients.isEmpty()) {
            return;
        }

        String title = buildNewRequestTitle(request);
        String message = buildNewRequestMessage(request);

        List<NotificationEntity> notifications = new ArrayList<>(uniqueRecipients.size());
        for (UserEntity recipient : uniqueRecipients.values()) {
            notifications.add(buildNotification(
                    recipient,
                    request,
                    NotificationType.NEW_REQUEST,
                    title,
                    message,
                    now
            ));
        }
        List<NotificationEntity> saved = notificationRepository.saveAll(notifications);
        List<NotificationEntity> toPublish = (saved != null && !saved.isEmpty()) ? saved : notifications;
        Long requestId = request.getId();
        for (UserEntity recipient : uniqueRecipients.values()) {
            scheduleEmailAfterCommit(
                    recipient.getId(),
                    recipient.getEmail(),
                    title,
                    message,
                    NotificationType.NEW_REQUEST,
                    requestId
            );
        }
        scheduleSseBatchAfterCommit(toPublish);
    }

    /**
     * Dispatches a {@code REQUEST_APPROVED} notification to the request initiator if active.
     */
    @Transactional
    public void dispatchRequestApprovedNotification(RequestEntity request) {
        Objects.requireNonNull(request, "request must not be null");
        String idSuffix = request.getId() != null ? " #" + request.getId() : "";
        String title = "Заявка одобрена" + idSuffix;
        String message = "Ваша заявка" + idSuffix
                + " на период " + request.getStartDate() + " — " + request.getEndDate()
                + " одобрена.";
        dispatchRequesterDecisionNotification(request, NotificationType.REQUEST_APPROVED, title, message);
    }

    /**
     * Dispatches a {@code REQUEST_REJECTED} notification with the rejection reason to the initiator if active.
     */
    @Transactional
    public void dispatchRequestRejectedNotification(RequestEntity request, String rejectionReason) {
        Objects.requireNonNull(request, "request must not be null");
        String idSuffix = request.getId() != null ? " #" + request.getId() : "";
        String reasonPart = rejectionReason != null && !rejectionReason.isBlank()
                ? rejectionReason.trim()
                : "Причина не указана";
        String title = "Заявка отклонена" + idSuffix;
        String message = "Ваша заявка" + idSuffix
                + " на период " + request.getStartDate() + " — " + request.getEndDate()
                + " отклонена. Причина: " + reasonPart;
        dispatchRequesterDecisionNotification(request, NotificationType.REQUEST_REJECTED, title, message);
    }

    /**
     * Dispatches an {@code EXTENSION_DECISION} notification to the request initiator if active.
     */
    @Transactional
    public void dispatchExtensionDecisionNotification(RequestEntity request, RequestExtensionEntity extension) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(extension, "extension must not be null");
        RequestExtensionStatus status = extension.getStatus();
        if (status != RequestExtensionStatus.APPROVED && status != RequestExtensionStatus.REJECTED) {
            return;
        }
        String idSuffix = request.getId() != null ? " #" + request.getId() : "";
        if (status == RequestExtensionStatus.APPROVED) {
            String title = "Продление заявки одобрено" + idSuffix;
            String message = "Продление вашей заявки" + idSuffix
                    + " одобрено до " + extension.getNewEndDate() + ".";
            dispatchRequesterDecisionNotification(request, NotificationType.EXTENSION_DECISION, title, message);
            return;
        }
        String reason = extension.getRejectionReason();
        String reasonPart = reason != null && !reason.isBlank()
                ? reason.trim()
                : "Причина не указана";
        String title = "Продление заявки отклонено" + idSuffix;
        String message = "Продление вашей заявки" + idSuffix
                + " отклонено. Причина: " + reasonPart;
        dispatchRequesterDecisionNotification(request, NotificationType.EXTENSION_DECISION, title, message);
    }

    private void dispatchRequesterDecisionNotification(
            RequestEntity request,
            NotificationType type,
            String title,
            String message
    ) {
        UserEntity requester = request.getUser();
        if (requester == null || !requester.isActive()) {
            return;
        }
        NotificationEntity notification = buildNotification(
                requester,
                request,
                type,
                title,
                message,
                clock.instant()
        );
        NotificationEntity saved = notificationRepository.save(notification);
        NotificationEntity toPublish = saved != null ? saved : notification;
        scheduleEmailAfterCommit(
                requester.getId(),
                requester.getEmail(),
                notification.getTitle(),
                notification.getMessage(),
                type,
                request.getId()
        );
        scheduleSseAfterCommit(requester.getId(), toDto(toPublish));
    }

    /**
     * Dispatches a deduplicated {@code RETURN_REMINDER} notification (and email) to the active
     * request initiator for the specified {@link ReturnReminderWindow} and current {@code endDate}.
     *
     * @return {@code true} if a new notification was created, {@code false} if skipped or deduplicated
     */
    @Transactional
    public boolean dispatchReturnReminderNotification(RequestEntity request, ReturnReminderWindow window) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(window, "window must not be null");
        if (request.getId() == null || request.getEndDate() == null) {
            return false;
        }
        UserEntity requester = request.getUser();
        if (requester == null || !requester.isActive() || requester.getId() == null) {
            return false;
        }

        String title = truncateTitle("Напоминание о возврате (" + window.getLabel() + ") #" + request.getId());
        String message = "До окончания срока возврата по заявке #" + request.getId()
                + " осталось не более " + window.getLabel()
                + ". Срок возврата: " + request.getEndDate() + ".";

        boolean alreadyExists = notificationRepository.existsByUserIdAndRequestIdAndNotificationTypeAndTitleAndMessage(
                requester.getId(),
                request.getId(),
                NotificationType.RETURN_REMINDER,
                title,
                message
        );
        if (alreadyExists) {
            return false;
        }

        NotificationEntity notification = buildNotification(
                requester,
                request,
                NotificationType.RETURN_REMINDER,
                title,
                message,
                clock.instant()
        );
        NotificationEntity saved = notificationRepository.save(notification);
        NotificationEntity toPublish = saved != null ? saved : notification;
        scheduleEmailAfterCommit(
                requester.getId(),
                requester.getEmail(),
                notification.getTitle(),
                notification.getMessage(),
                NotificationType.RETURN_REMINDER,
                request.getId()
        );
        scheduleSseAfterCommit(requester.getId(), toDto(toPublish));
        return true;
    }

    /**
     * Dispatches {@code OVERDUE_ALERT} notifications (and emails) to the active requester and all
     * active {@code ADMIN}, {@code CURATOR}, and matching {@code EVENT_CURATOR} recipients without duplicates.
     *
     * @return number of created web notifications
     */
    @Transactional
    public int dispatchOverdueAlertNotifications(RequestEntity request) {
        Objects.requireNonNull(request, "request must not be null");
        Instant now = clock.instant();
        Long eventId = request.getEvent() != null ? request.getEvent().getId() : null;

        Map<Long, UserEntity> uniqueRecipients = new LinkedHashMap<>();
        UserEntity requester = request.getUser();
        if (requester != null && requester.getId() != null && requester.isActive()) {
            uniqueRecipients.putIfAbsent(requester.getId(), requester);
        }

        List<UserEntity> staffRecipients =
                userRoleRepository.findActiveNewRequestNotificationRecipients(eventId, now);
        for (UserEntity recipient : staffRecipients) {
            if (recipient != null && recipient.getId() != null && recipient.isActive()) {
                uniqueRecipients.putIfAbsent(recipient.getId(), recipient);
            }
        }
        if (uniqueRecipients.isEmpty()) {
            return 0;
        }

        String idSuffix = request.getId() != null ? " #" + request.getId() : "";
        String title = truncateTitle("Просрочен возврат оборудования" + idSuffix);
        String message = "Срок возврата по заявке" + idSuffix
                + " истёк (" + request.getEndDate() + "). Заявка переведена в статус OVERDUE.";

        List<NotificationEntity> notifications = new ArrayList<>(uniqueRecipients.size());
        for (UserEntity recipient : uniqueRecipients.values()) {
            notifications.add(buildNotification(
                    recipient,
                    request,
                    NotificationType.OVERDUE_ALERT,
                    title,
                    message,
                    now
            ));
        }
        List<NotificationEntity> saved = notificationRepository.saveAll(notifications);
        List<NotificationEntity> toPublish = (saved != null && !saved.isEmpty()) ? saved : notifications;
        Long requestId = request.getId();
        for (UserEntity recipient : uniqueRecipients.values()) {
            scheduleEmailAfterCommit(
                    recipient.getId(),
                    recipient.getEmail(),
                    title,
                    message,
                    NotificationType.OVERDUE_ALERT,
                    requestId
            );
        }
        scheduleSseBatchAfterCommit(toPublish);
        return notifications.size();
    }

    private void scheduleEmailAfterCommit(
            Long recipientUserId,
            String recipientEmail,
            String subject,
            String body,
            NotificationType type,
            Long requestId
    ) {
        if (emailNotificationService == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emailNotificationService.sendNotificationEmail(
                            recipientUserId, recipientEmail, subject, body, type, requestId);
                }
            });
            return;
        }
        emailNotificationService.sendNotificationEmail(
                recipientUserId, recipientEmail, subject, body, type, requestId);
    }

    private void scheduleSseBatchAfterCommit(List<NotificationEntity> notifications) {
        if (notificationSseService == null || notifications == null || notifications.isEmpty()) {
            return;
        }
        for (NotificationEntity entity : notifications) {
            if (entity != null && entity.getUser() != null && entity.getUser().getId() != null) {
                scheduleSseAfterCommit(entity.getUser().getId(), toDto(entity));
            }
        }
    }

    private void scheduleSseAfterCommit(Long recipientUserId, NotificationDto dto) {
        if (notificationSseService == null || recipientUserId == null || dto == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    notificationSseService.publishNotification(recipientUserId, dto);
                }
            });
            return;
        }
        notificationSseService.publishNotification(recipientUserId, dto);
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

    protected NotificationEntity buildNotification(
            UserEntity recipient,
            RequestEntity request,
            NotificationType notificationType,
            String title,
            String message,
            Instant createdAt
    ) {
        Objects.requireNonNull(recipient, "recipient must not be null");
        Objects.requireNonNull(notificationType, "notificationType must not be null");
        String boundedTitle = truncateTitle(Objects.requireNonNull(title, "title must not be null"));
        String nonNullMessage = Objects.requireNonNull(message, "message must not be null");

        NotificationEntity notification = new NotificationEntity();
        notification.setUser(recipient);
        notification.setRequest(request);
        notification.setNotificationType(notificationType);
        notification.setTitle(boundedTitle);
        notification.setMessage(nonNullMessage);
        notification.setRead(false);
        notification.setReadAt(null);
        notification.setCreatedAt(createdAt != null ? createdAt : clock.instant());
        return notification;
    }

    private static String buildNewRequestTitle(RequestEntity request) {
        String idSuffix = request.getId() != null ? " #" + request.getId() : "";
        return truncateTitle("Новая заявка на бронирование" + idSuffix);
    }

    private static String buildNewRequestMessage(RequestEntity request) {
        String requesterName = request.getUser() != null && request.getUser().getFullName() != null
                ? request.getUser().getFullName()
                : "Пользователь";
        String idPart = request.getId() != null ? " #" + request.getId() : "";
        String eventPart = request.getEvent() != null && request.getEvent().getTitle() != null
                ? " (мероприятие: " + request.getEvent().getTitle() + ")"
                : "";
        return requesterName
                + " создал(а) заявку" + idPart + eventPart
                + " на период " + request.getStartDate() + " — " + request.getEndDate()
                + ". Назначение: " + request.getPurpose();
    }

    private static String truncateTitle(String title) {
        return title.length() <= MAX_TITLE_LENGTH ? title : title.substring(0, MAX_TITLE_LENGTH);
    }
}
