package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.repository.PasswordResetTokenRepository;
import ru.handoff.repository.RefreshTokenRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Executes background maintenance tasks for request lifecycles: return reminders, overdue
 * transitions, and automatic expiration. Each candidate request is processed in its own isolated
 * transaction so a failure on one record never rolls back the batch.
 */
@Slf4j
@Service
public class RequestLifecycleMaintenanceService {

    static final int BATCH_SIZE = 200;
    private static final Duration REMINDER_HORIZON_24H = Duration.ofHours(24);
    private static final Duration REMINDER_HORIZON_2H = Duration.ofHours(2);
    private static final Duration EXPIRED_TOKEN_RETENTION = Duration.ofDays(7);

    private final RequestRepository requestRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final NotificationDispatchService notificationDispatchService;
    private final RequestStatusHistoryService requestStatusHistoryService;
    private final TransactionOperations transactionOperations;
    private final Clock clock;

    @Autowired
    public RequestLifecycleMaintenanceService(
            RequestRepository requestRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            NotificationDispatchService notificationDispatchService,
            RequestStatusHistoryService requestStatusHistoryService,
            TransactionOperations transactionOperations
    ) {
        this(
                requestRepository,
                requestItemUnitRepository,
                refreshTokenRepository,
                passwordResetTokenRepository,
                notificationDispatchService,
                requestStatusHistoryService,
                transactionOperations,
                Clock.systemUTC()
        );
    }

    RequestLifecycleMaintenanceService(
            RequestRepository requestRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            NotificationDispatchService notificationDispatchService,
            RequestStatusHistoryService requestStatusHistoryService,
            TransactionOperations transactionOperations,
            Clock clock
    ) {
        this.requestRepository = Objects.requireNonNull(requestRepository, "requestRepository must not be null");
        this.requestItemUnitRepository = Objects.requireNonNull(
                requestItemUnitRepository, "requestItemUnitRepository must not be null");
        this.refreshTokenRepository = Objects.requireNonNull(
                refreshTokenRepository, "refreshTokenRepository must not be null");
        this.passwordResetTokenRepository = Objects.requireNonNull(
                passwordResetTokenRepository, "passwordResetTokenRepository must not be null");
        this.notificationDispatchService = Objects.requireNonNull(
                notificationDispatchService, "notificationDispatchService must not be null");
        this.requestStatusHistoryService = Objects.requireNonNull(
                requestStatusHistoryService, "requestStatusHistoryService must not be null");
        this.transactionOperations = Objects.requireNonNull(
                transactionOperations, "transactionOperations must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Dispatches deduplicated return reminder notifications for {@code ISSUED} requests due within
     * 2 hours or 24 hours.
     *
     * @return number of reminder notifications created
     */
    public int processReturnReminders() {
        Instant now = clock.instant();
        Instant horizon24h = now.plus(REMINDER_HORIZON_24H);
        Instant horizon2h = now.plus(REMINDER_HORIZON_2H);

        List<Long> candidateIds = requestRepository.findReturnReminderCandidateIds(
                now, horizon24h, PageRequest.of(0, BATCH_SIZE));
        int sentCount = 0;

        for (Long requestId : candidateIds) {
            try {
                Boolean sent = transactionOperations.execute(status -> {
                    RequestEntity request = requestRepository.lockById(requestId).orElse(null);
                    if (request == null
                            || request.getStatus() != RequestStatus.ISSUED
                            || request.getEndDate() == null
                            || !request.getEndDate().isAfter(now)) {
                        return Boolean.FALSE;
                    }
                    ReturnReminderWindow window;
                    if (!request.getEndDate().isAfter(horizon2h)) {
                        window = ReturnReminderWindow.WITHIN_2_HOURS;
                    } else if (!request.getEndDate().isAfter(horizon24h)) {
                        window = ReturnReminderWindow.WITHIN_24_HOURS;
                    } else {
                        return Boolean.FALSE;
                    }
                    return notificationDispatchService.dispatchReturnReminderNotification(request, window);
                });
                if (Boolean.TRUE.equals(sent)) {
                    sentCount++;
                }
            } catch (RuntimeException ex) {
                log.warn("Failed to process return reminder: requestId={}, error={}",
                        requestId, ex.getClass().getSimpleName());
            }
        }
        return sentCount;
    }

    /**
     * Transitions {@code ISSUED} requests past their return deadline to {@code OVERDUE} and
     * dispatches {@code OVERDUE_ALERT} notifications.
     *
     * @return number of requests transitioned to {@code OVERDUE}
     */
    public int processOverdueRequests() {
        Instant now = clock.instant();
        List<Long> candidateIds = requestRepository.findOverdueCandidateIds(now, PageRequest.of(0, BATCH_SIZE));
        int transitionedCount = 0;

        for (Long requestId : candidateIds) {
            try {
                Boolean transitioned = transactionOperations.execute(status -> {
                    RequestEntity request = requestRepository.lockById(requestId).orElse(null);
                    if (request == null
                            || request.getStatus() != RequestStatus.ISSUED
                            || request.getEndDate() == null
                            || !request.getEndDate().isBefore(now)) {
                        return Boolean.FALSE;
                    }
                    request.setStatus(RequestStatus.OVERDUE);
                    requestRepository.save(request);
                    requestStatusHistoryService.recordTransition(
                            request,
                            RequestStatus.ISSUED,
                            RequestStatus.OVERDUE,
                            null,
                            "Automatically marked overdue after return deadline",
                            now
                    );
                    notificationDispatchService.dispatchOverdueAlertNotifications(request);
                    log.info("Request transitioned to OVERDUE: requestId={}, fromStatus=ISSUED", requestId);
                    return Boolean.TRUE;
                });
                if (Boolean.TRUE.equals(transitioned)) {
                    transitionedCount++;
                }
            } catch (RuntimeException ex) {
                log.warn("Failed to transition overdue request: requestId={}, error={}",
                        requestId, ex.getClass().getSimpleName());
            }
        }
        return transitionedCount;
    }

    /**
     * Expires {@code PENDING} requests whose {@code startDate <= now} and {@code APPROVED} requests
     * whose {@code endDate <= now} (releasing reserved equipment units for expired approved requests).
     *
     * @return total number of requests transitioned to {@code EXPIRED}
     */
    public int processExpiredRequests() {
        Instant now = clock.instant();
        int expiredCount = 0;

        List<Long> pendingIds = requestRepository.findExpiredPendingCandidateIds(
                now, PageRequest.of(0, BATCH_SIZE));
        for (Long requestId : pendingIds) {
            try {
                Boolean expired = transactionOperations.execute(status -> {
                    RequestEntity request = requestRepository.lockById(requestId).orElse(null);
                    if (request == null
                            || request.getStatus() != RequestStatus.PENDING
                            || request.getStartDate() == null
                            || request.getStartDate().isAfter(now)) {
                        return Boolean.FALSE;
                    }
                    request.setStatus(RequestStatus.EXPIRED);
                    requestRepository.save(request);
                    requestStatusHistoryService.recordTransition(
                            request,
                            RequestStatus.PENDING,
                            RequestStatus.EXPIRED,
                            null,
                            "Automatically expired after start date",
                            now
                    );
                    log.info("Request transitioned to EXPIRED: requestId={}, fromStatus=PENDING", requestId);
                    return Boolean.TRUE;
                });
                if (Boolean.TRUE.equals(expired)) {
                    expiredCount++;
                }
            } catch (RuntimeException ex) {
                log.warn("Failed to expire pending request: requestId={}, error={}",
                        requestId, ex.getClass().getSimpleName());
            }
        }

        List<Long> approvedIds = requestRepository.findExpiredApprovedCandidateIds(
                now, PageRequest.of(0, BATCH_SIZE));
        for (Long requestId : approvedIds) {
            try {
                Boolean expired = transactionOperations.execute(status -> {
                    RequestEntity request = requestRepository.lockById(requestId).orElse(null);
                    if (request == null
                            || request.getStatus() != RequestStatus.APPROVED
                            || request.getEndDate() == null
                            || request.getEndDate().isAfter(now)) {
                        return Boolean.FALSE;
                    }
                    request.setStatus(RequestStatus.EXPIRED);
                    requestRepository.save(request);
                    requestStatusHistoryService.recordTransition(
                            request,
                            RequestStatus.APPROVED,
                            RequestStatus.EXPIRED,
                            null,
                            "Automatically expired after end date",
                            now
                    );
                    requestItemUnitRepository.deleteByRequestId(requestId);
                    log.info("Request transitioned to EXPIRED and reserved units released: requestId={}, fromStatus=APPROVED",
                            requestId);
                    return Boolean.TRUE;
                });
                if (Boolean.TRUE.equals(expired)) {
                    expiredCount++;
                }
            } catch (RuntimeException ex) {
                log.warn("Failed to expire approved request: requestId={}, error={}",
                        requestId, ex.getClass().getSimpleName());
            }
        }

        return expiredCount;
    }

    /**
     * Deletes refresh and password reset tokens that expired more than 7 days ago.
     *
     * @return total number of deleted token rows
     */
    public int purgeExpiredAuthTokens() {
        Instant cutoff = clock.instant().minus(EXPIRED_TOKEN_RETENTION);
        Integer deleted = transactionOperations.execute(status -> {
            int deletedRefresh = refreshTokenRepository.deleteExpiredBefore(cutoff);
            int deletedReset = passwordResetTokenRepository.deleteExpiredBefore(cutoff);
            return deletedRefresh + deletedReset;
        });
        int totalDeleted = deleted != null ? deleted : 0;
        if (totalDeleted > 0) {
            log.info("Purged expired auth tokens: deletedCount={}", totalDeleted);
        }
        return totalDeleted;
    }
}
