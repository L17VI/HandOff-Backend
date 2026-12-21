package ru.handoff.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionOperations;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.UserEntity;
import ru.handoff.repository.NotificationRepository;
import ru.handoff.repository.PasswordResetTokenRepository;
import ru.handoff.repository.RefreshTokenRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.UserRoleRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequestLifecycleMaintenanceServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-19T10:00:00Z");

    @Mock
    private RequestRepository requestRepository;

    @Mock
    private RequestItemUnitRepository requestItemUnitRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private EmailNotificationService emailNotificationService;

    @Mock
    private RequestStatusHistoryService requestStatusHistoryService;

    private RequestLifecycleMaintenanceService createService(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        NotificationDispatchService dispatchService = new NotificationDispatchService(
                userRoleRepository,
                notificationRepository,
                emailNotificationService,
                clock
        );
        return new RequestLifecycleMaintenanceService(
                requestRepository,
                requestItemUnitRepository,
                refreshTokenRepository,
                passwordResetTokenRepository,
                dispatchService,
                requestStatusHistoryService,
                TransactionOperations.withoutTransaction(),
                clock
        );
    }

    @Test
    void shouldSend24hAnd2hReturnRemindersDeduplicatedAndResendAfterExtension() {
        UserEntity student = user(7L, "student@handoff.local", true);
        RequestEntity req24 = request(101L, student, null, RequestStatus.ISSUED,
                FIXED_NOW.minus(Duration.ofDays(1)), FIXED_NOW.plus(Duration.ofHours(20)));
        RequestEntity req2 = request(102L, student, null, RequestStatus.ISSUED,
                FIXED_NOW.minus(Duration.ofDays(1)), FIXED_NOW.plus(Duration.ofHours(2)));

        RequestLifecycleMaintenanceService service = createService(FIXED_NOW);
        when(requestRepository.findReturnReminderCandidateIds(eq(FIXED_NOW), eq(FIXED_NOW.plus(Duration.ofHours(24))), any(Pageable.class)))
                .thenReturn(List.of(101L, 102L));
        when(requestRepository.lockById(101L)).thenReturn(Optional.of(req24));
        when(requestRepository.lockById(102L)).thenReturn(Optional.of(req2));
        when(notificationRepository.existsByUserIdAndRequestIdAndNotificationTypeAndTitleAndMessage(
                anyLong(), anyLong(), eq(NotificationType.RETURN_REMINDER), any(), any()))
                .thenReturn(false);

        int firstRun = service.processReturnReminders();
        assertThat(firstRun).isEqualTo(2);

        ArgumentCaptor<NotificationEntity> notifCaptor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository, times(2)).save(notifCaptor.capture());
        List<NotificationEntity> saved = notifCaptor.getAllValues();
        assertThat(saved.get(0).getTitle()).contains("24 ч").contains("#101");
        assertThat(saved.get(1).getTitle()).contains("2 ч").contains("#102");
        verify(emailNotificationService, times(2)).sendNotificationEmail(
                eq(7L), eq("student@handoff.local"), any(), any(), eq(NotificationType.RETURN_REMINDER), anyLong());

        // Repeat in the same window -> deduplicated
        when(notificationRepository.existsByUserIdAndRequestIdAndNotificationTypeAndTitleAndMessage(
                eq(7L), eq(101L), eq(NotificationType.RETURN_REMINDER), eq(saved.get(0).getTitle()), eq(saved.get(0).getMessage())))
                .thenReturn(true);
        when(notificationRepository.existsByUserIdAndRequestIdAndNotificationTypeAndTitleAndMessage(
                eq(7L), eq(102L), eq(NotificationType.RETURN_REMINDER), eq(saved.get(1).getTitle()), eq(saved.get(1).getMessage())))
                .thenReturn(true);
        assertThat(service.processReturnReminders()).isZero();

        // Advance time so req24 enters 2h window -> sends second reminder
        Instant later = FIXED_NOW.plus(Duration.ofHours(18).plusMinutes(30));
        RequestLifecycleMaintenanceService laterService = createService(later);
        when(requestRepository.findReturnReminderCandidateIds(eq(later), eq(later.plus(Duration.ofHours(24))), any(Pageable.class)))
                .thenReturn(List.of(101L));
        assertThat(laterService.processReturnReminders()).isEqualTo(1);

        // Request extended to a new endDate -> sends again for the new deadline
        req24.setEndDate(later.plus(Duration.ofHours(22)));
        assertThat(laterService.processReturnReminders()).isEqualTo(1);
    }

    @Test
    void shouldTransitionOverdueIssuedRequestsAndAlertDeduplicatedRecipients() {
        UserEntity student = user(7L, "student@handoff.local", true);
        UserEntity admin = user(1L, "admin@handoff.local", true);
        UserEntity curator = user(2L, "curator@handoff.local", true);
        UserEntity inactiveCurator = user(99L, "inactive@handoff.local", false);

        EventEntity event = new EventEntity();
        event.setId(5L);

        RequestEntity overdueReq = request(201L, student, event, RequestStatus.ISSUED,
                FIXED_NOW.minus(Duration.ofDays(2)), FIXED_NOW.minus(Duration.ofMinutes(1)));
        RequestEntity notOverdueReq = request(202L, student, event, RequestStatus.ISSUED,
                FIXED_NOW.minus(Duration.ofDays(1)), FIXED_NOW);

        RequestLifecycleMaintenanceService service = createService(FIXED_NOW);
        when(requestRepository.findOverdueCandidateIds(eq(FIXED_NOW), any(Pageable.class)))
                .thenReturn(List.of(201L, 202L));
        when(requestRepository.lockById(201L)).thenReturn(Optional.of(overdueReq));
        when(requestRepository.lockById(202L)).thenReturn(Optional.of(notOverdueReq));
        when(userRoleRepository.findActiveNewRequestNotificationRecipients(5L, FIXED_NOW))
                .thenReturn(List.of(admin, curator, student, inactiveCurator));

        int transitioned = service.processOverdueRequests();
        assertThat(transitioned).isEqualTo(1);
        assertThat(overdueReq.getStatus()).isEqualTo(RequestStatus.OVERDUE);
        assertThat(notOverdueReq.getStatus()).isEqualTo(RequestStatus.ISSUED);
        verify(requestRepository).save(overdueReq);
        verify(requestRepository, never()).save(notOverdueReq);
        verify(requestStatusHistoryService).recordTransition(
                overdueReq, RequestStatus.ISSUED, RequestStatus.OVERDUE, null,
                "Automatically marked overdue after return deadline", FIXED_NOW);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationRepository).saveAll(captor.capture());
        List<NotificationEntity> alerts = captor.getValue();
        assertThat(alerts).extracting(n -> n.getUser().getId()).containsExactly(7L, 1L, 2L);
        assertThat(alerts).allSatisfy(n -> {
            assertThat(n.getNotificationType()).isEqualTo(NotificationType.OVERDUE_ALERT);
            assertThat(n.getRequest()).isSameAs(overdueReq);
            assertThat(n.isRead()).isFalse();
        });
        verify(emailNotificationService, times(3)).sendNotificationEmail(
                anyLong(), any(), any(), any(), eq(NotificationType.OVERDUE_ALERT), eq(201L));
    }

    @Test
    void shouldExpirePendingAndEndedApprovedOnlyAndReleaseUnitsForApproved() {
        UserEntity student = user(7L, "student@handoff.local", true);
        RequestEntity expiredPending = request(301L, student, null, RequestStatus.PENDING,
                FIXED_NOW, FIXED_NOW.plus(Duration.ofHours(5)));
        RequestEntity expiredApproved = request(302L, student, null, RequestStatus.APPROVED,
                FIXED_NOW.minus(Duration.ofDays(2)), FIXED_NOW);
        RequestEntity activeApproved = request(303L, student, null, RequestStatus.APPROVED,
                FIXED_NOW.minus(Duration.ofHours(1)), FIXED_NOW.plus(Duration.ofHours(5)));
        RequestEntity issuedPastEnd = request(304L, student, null, RequestStatus.ISSUED,
                FIXED_NOW.minus(Duration.ofDays(2)), FIXED_NOW.minus(Duration.ofHours(1)));

        RequestLifecycleMaintenanceService service = createService(FIXED_NOW);
        when(requestRepository.findExpiredPendingCandidateIds(eq(FIXED_NOW), any(Pageable.class)))
                .thenReturn(List.of(301L));
        when(requestRepository.findExpiredApprovedCandidateIds(eq(FIXED_NOW), any(Pageable.class)))
                .thenReturn(List.of(302L, 303L, 304L));
        when(requestRepository.lockById(301L)).thenReturn(Optional.of(expiredPending));
        when(requestRepository.lockById(302L)).thenReturn(Optional.of(expiredApproved));
        when(requestRepository.lockById(303L)).thenReturn(Optional.of(activeApproved));
        when(requestRepository.lockById(304L)).thenReturn(Optional.of(issuedPastEnd));

        int expiredCount = service.processExpiredRequests();
        assertThat(expiredCount).isEqualTo(2);
        assertThat(expiredPending.getStatus()).isEqualTo(RequestStatus.EXPIRED);
        assertThat(expiredApproved.getStatus()).isEqualTo(RequestStatus.EXPIRED);
        assertThat(activeApproved.getStatus()).isEqualTo(RequestStatus.APPROVED);
        assertThat(issuedPastEnd.getStatus()).isEqualTo(RequestStatus.ISSUED);

        verify(requestItemUnitRepository).deleteByRequestId(302L);
        verify(requestStatusHistoryService).recordTransition(
                expiredPending, RequestStatus.PENDING, RequestStatus.EXPIRED, null,
                "Automatically expired after start date", FIXED_NOW);
        verify(requestStatusHistoryService).recordTransition(
                expiredApproved, RequestStatus.APPROVED, RequestStatus.EXPIRED, null,
                "Automatically expired after end date", FIXED_NOW);
        verify(requestItemUnitRepository, never()).deleteByRequestId(301L);
        verify(requestItemUnitRepository, never()).deleteByRequestId(303L);
        verify(requestItemUnitRepository, never()).deleteByRequestId(304L);
        verify(notificationRepository, never()).save(any());
        verify(notificationRepository, never()).saveAll(any());
    }

    @Test
    void shouldPurgeExpiredAuthTokensOlderThanSevenDays() {
        RequestLifecycleMaintenanceService service = createService(FIXED_NOW);
        Instant expectedCutoff = FIXED_NOW.minus(Duration.ofDays(7));

        when(refreshTokenRepository.deleteExpiredBefore(expectedCutoff)).thenReturn(3);
        when(passwordResetTokenRepository.deleteExpiredBefore(expectedCutoff)).thenReturn(2);
        assertThat(service.purgeExpiredAuthTokens()).isEqualTo(5);

        when(refreshTokenRepository.deleteExpiredBefore(expectedCutoff)).thenReturn(0);
        when(passwordResetTokenRepository.deleteExpiredBefore(expectedCutoff)).thenReturn(0);
        assertThat(service.purgeExpiredAuthTokens()).isZero();
    }

    private static UserEntity user(Long id, String email, boolean active) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setEmail(email);
        user.setFullName("User " + id);
        user.setActive(active);
        return user;
    }

    private static RequestEntity request(
            Long id,
            UserEntity user,
            EventEntity event,
            RequestStatus status,
            Instant startDate,
            Instant endDate
    ) {
        RequestEntity req = new RequestEntity();
        req.setId(id);
        req.setUser(user);
        req.setEvent(event);
        req.setStatus(status);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setPurpose("Test");
        req.setUsageLocation("D401");
        return req;
    }
}
