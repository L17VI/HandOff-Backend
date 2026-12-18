package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.entity.EventEntity;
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
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationDispatchServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private NotificationRepository notificationRepository;

    private NotificationDispatchService service;

    @BeforeEach
    void setUp() {
        service = new NotificationDispatchService(
                userRoleRepository,
                notificationRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldSkipNonPendingRequests() {
        RequestEntity approved = new RequestEntity();
        approved.setId(10L);
        approved.setStatus(RequestStatus.APPROVED);

        service.dispatchNewRequestNotifications(approved);

        verifyNoInteractions(userRoleRepository, notificationRepository);
    }

    @Test
    void shouldDeduplicateRecipientsAndCreateUnreadNewRequestNotificationsWithEvent() {
        UserEntity requester = user(7L, "Иван Студентов", true);
        EventEntity event = new EventEntity();
        event.setId(3L);
        event.setTitle("День открытых дверей");

        RequestEntity request = new RequestEntity();
        request.setId(104L);
        request.setUser(requester);
        request.setEvent(event);
        request.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        request.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));
        request.setPurpose("Выставка проектов");
        request.setStatus(RequestStatus.PENDING);

        UserEntity admin = user(1L, "Админ", true);
        UserEntity curatorAndEventCurator = user(2L, "Куратор", true);
        UserEntity duplicateCurator = user(2L, "Куратор", true);
        UserEntity inactiveShouldBeSkipped = user(99L, "Отключен", false);

        when(userRoleRepository.findActiveNewRequestNotificationRecipients(3L, FIXED_NOW))
                .thenReturn(List.of(admin, curatorAndEventCurator, duplicateCurator, inactiveShouldBeSkipped));

        service.dispatchNewRequestNotifications(request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationRepository).saveAll(captor.capture());

        List<NotificationEntity> saved = captor.getValue();
        assertThat(saved).hasSize(2);
        assertThat(saved).extracting(n -> n.getUser().getId()).containsExactly(1L, 2L);
        assertThat(saved).allSatisfy(n -> {
            assertThat(n.getRequest()).isSameAs(request);
            assertThat(n.getNotificationType()).isEqualTo(NotificationType.NEW_REQUEST);
            assertThat(n.isRead()).isFalse();
            assertThat(n.getReadAt()).isNull();
            assertThat(n.getCreatedAt()).isEqualTo(FIXED_NOW);
            assertThat(n.getTitle()).contains("#104").hasSizeLessThanOrEqualTo(255);
            assertThat(n.getMessage())
                    .contains("Иван Студентов")
                    .contains("День открытых дверей")
                    .contains("Выставка проектов");
        });
    }

    @Test
    void shouldHandleNullEventAndNoRecipientsWithoutSaving() {
        UserEntity requester = user(7L, "Иван", true);
        RequestEntity request = new RequestEntity();
        request.setId(105L);
        request.setUser(requester);
        request.setEvent(null);
        request.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        request.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));
        request.setPurpose("Тестирование");
        request.setStatus(RequestStatus.PENDING);

        when(userRoleRepository.findActiveNewRequestNotificationRecipients(null, FIXED_NOW))
                .thenReturn(List.of());

        service.dispatchNewRequestNotifications(request);

        verify(notificationRepository, never()).saveAll(any());
    }

    @Test
    void shouldDispatchApprovedAndRejectedDecisionNotificationsToActiveRequesterOnly() {
        UserEntity activeRequester = user(7L, "Иван Студентов", true);
        UserEntity inactiveRequester = user(8L, "Отключен", false);

        RequestEntity approvedReq = new RequestEntity();
        approvedReq.setId(201L);
        approvedReq.setUser(activeRequester);
        approvedReq.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        approvedReq.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));

        service.dispatchRequestApprovedNotification(approvedReq);

        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        NotificationEntity approvedNotif = captor.getValue();
        assertThat(approvedNotif.getUser()).isSameAs(activeRequester);
        assertThat(approvedNotif.getRequest()).isSameAs(approvedReq);
        assertThat(approvedNotif.getNotificationType()).isEqualTo(NotificationType.REQUEST_APPROVED);
        assertThat(approvedNotif.isRead()).isFalse();
        assertThat(approvedNotif.getReadAt()).isNull();
        assertThat(approvedNotif.getCreatedAt()).isEqualTo(FIXED_NOW);
        assertThat(approvedNotif.getTitle()).contains("#201");

        RequestEntity rejectedReq = new RequestEntity();
        rejectedReq.setId(202L);
        rejectedReq.setUser(activeRequester);
        rejectedReq.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        rejectedReq.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));

        service.dispatchRequestRejectedNotification(rejectedReq, "Оборудование на профилактике");
        verify(notificationRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        NotificationEntity rejectedNotif = captor.getValue();
        assertThat(rejectedNotif.getNotificationType()).isEqualTo(NotificationType.REQUEST_REJECTED);
        assertThat(rejectedNotif.getMessage()).contains("Оборудование на профилактике");

        RequestEntity inactiveReq = new RequestEntity();
        inactiveReq.setId(203L);
        inactiveReq.setUser(inactiveRequester);
        service.dispatchRequestApprovedNotification(inactiveReq);
        service.dispatchRequestRejectedNotification(inactiveReq, "Причина");
        verify(notificationRepository, org.mockito.Mockito.times(2)).save(any());
    }

    @Test
    void shouldDispatchExtensionDecisionNotificationsAndSkipPendingOrInactive() {
        UserEntity activeRequester = user(7L, "Иван Студентов", true);
        UserEntity inactiveRequester = user(8L, "Отключен", false);

        RequestEntity req = new RequestEntity();
        req.setId(301L);
        req.setUser(activeRequester);

        RequestExtensionEntity approvedExt = new RequestExtensionEntity();
        approvedExt.setStatus(RequestExtensionStatus.APPROVED);
        approvedExt.setNewEndDate(Instant.parse("2026-12-22T18:00:00Z"));
        service.dispatchExtensionDecisionNotification(req, approvedExt);

        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        NotificationEntity approvedNotif = captor.getValue();
        assertThat(approvedNotif.getNotificationType()).isEqualTo(NotificationType.EXTENSION_DECISION);
        assertThat(approvedNotif.getTitle()).contains("#301");
        assertThat(approvedNotif.getMessage()).contains("2026-12-22T18:00:00Z");

        RequestExtensionEntity rejectedExt = new RequestExtensionEntity();
        rejectedExt.setStatus(RequestExtensionStatus.REJECTED);
        rejectedExt.setRejectionReason("Техника нужна другому студенту");
        service.dispatchExtensionDecisionNotification(req, rejectedExt);

        verify(notificationRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        NotificationEntity rejectedNotif = captor.getValue();
        assertThat(rejectedNotif.getNotificationType()).isEqualTo(NotificationType.EXTENSION_DECISION);
        assertThat(rejectedNotif.getMessage()).contains("Техника нужна другому студенту");

        RequestExtensionEntity pendingExt = new RequestExtensionEntity();
        pendingExt.setStatus(RequestExtensionStatus.PENDING);
        service.dispatchExtensionDecisionNotification(req, pendingExt);

        RequestEntity inactiveReq = new RequestEntity();
        inactiveReq.setId(302L);
        inactiveReq.setUser(inactiveRequester);
        service.dispatchExtensionDecisionNotification(inactiveReq, approvedExt);

        verify(notificationRepository, org.mockito.Mockito.times(2)).save(any());
    }

    private static UserEntity user(Long id, String fullName, boolean active) {
        UserEntity entity = new UserEntity();
        entity.setId(id);
        entity.setFullName(fullName);
        entity.setActive(active);
        return entity;
    }
}
