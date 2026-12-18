package ru.handoff.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import ru.handoff.dto.MarkAllNotificationsReadResponse;
import ru.handoff.dto.NotificationDto;
import ru.handoff.dto.NotificationPageDto;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.NotificationRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-19T08:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Mock
    private NotificationRepository notificationRepository;

    private NotificationService service() {
        return new NotificationService(notificationRepository, FIXED_CLOCK);
    }

    @Test
    void getNotificationsAllShouldReturnPageMetadataAndUnreadCount() {
        NotificationDto dtoWithRequest = new NotificationDto(
                10L, 42L, NotificationType.REQUEST_APPROVED, "Approved", "Body 1",
                false, null, FIXED_NOW.minusSeconds(60));
        NotificationDto dtoWithoutRequest = new NotificationDto(
                9L, null, NotificationType.RETURN_REMINDER, "Reminder", "Body 2",
                true, FIXED_NOW.minusSeconds(30), FIXED_NOW.minusSeconds(120));

        PageRequest expectedPageable = PageRequest.of(0, 2);
        Page<NotificationDto> repoPage = new PageImpl<>(List.of(dtoWithRequest, dtoWithoutRequest), expectedPageable, 5);
        when(notificationRepository.findPageByUserId(eq(7L), eq(expectedPageable))).thenReturn(repoPage);
        when(notificationRepository.countByUserIdAndIsReadFalse(7L)).thenReturn(3L);

        NotificationPageDto result = service().getNotifications(7L, false, 0, 2);

        assertThat(result.items()).containsExactly(dtoWithRequest, dtoWithoutRequest);
        assertThat(result.items().get(1).requestId()).isNull();
        assertThat(result.page()).isEqualTo(0);
        assertThat(result.size()).isEqualTo(2);
        assertThat(result.totalElements()).isEqualTo(5L);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.unreadCount()).isEqualTo(3L);
        verify(notificationRepository, never()).findUnreadPageByUserId(any(), any());
    }

    @Test
    void getNotificationsUnreadOnlyShouldUseUnreadQuery() {
        NotificationDto unreadDto = new NotificationDto(
                12L, null, NotificationType.OVERDUE_ALERT, "Overdue", "Return soon",
                false, null, FIXED_NOW.minusSeconds(10));

        PageRequest expectedPageable = PageRequest.of(1, 10);
        Page<NotificationDto> repoPage = new PageImpl<>(List.of(unreadDto), expectedPageable, 11);
        when(notificationRepository.findUnreadPageByUserId(eq(7L), eq(expectedPageable))).thenReturn(repoPage);
        when(notificationRepository.countByUserIdAndIsReadFalse(7L)).thenReturn(11L);

        NotificationPageDto result = service().getNotifications(7L, true, 1, 10);

        assertThat(result.items()).containsExactly(unreadDto);
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(10);
        assertThat(result.totalElements()).isEqualTo(11L);
        assertThat(result.totalPages()).isEqualTo(2);
        assertThat(result.unreadCount()).isEqualTo(11L);
        verify(notificationRepository, never()).findPageByUserId(any(), any());
    }

    @Test
    void getNotificationsShouldRejectInvalidPaginationAndMissingUserId() {
        assertThatThrownBy(() -> service().getNotifications(null, false, 0, 20))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service().getNotifications(7L, false, -1, 20))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service().getNotifications(7L, false, 0, 0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service().getNotifications(7L, false, 0, 101))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(notificationRepository);
    }

    @Test
    void markAsReadShouldSetReadTrueAndClockInstant() {
        NotificationEntity entity = buildNotification(101L, 7L, 55L, false, null);
        when(notificationRepository.findById(101L)).thenReturn(Optional.of(entity));
        when(notificationRepository.save(entity)).thenReturn(entity);

        NotificationDto result = service().markAsRead(101L, 7L);

        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        assertThat(captor.getValue().isRead()).isTrue();
        assertThat(captor.getValue().getReadAt()).isEqualTo(FIXED_NOW);

        assertThat(result.id()).isEqualTo(101L);
        assertThat(result.requestId()).isEqualTo(55L);
        assertThat(result.isRead()).isTrue();
        assertThat(result.readAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void markAsReadShouldHandleNullRequest() {
        NotificationEntity entity = buildNotification(102L, 7L, null, false, null);
        when(notificationRepository.findById(102L)).thenReturn(Optional.of(entity));
        when(notificationRepository.save(entity)).thenReturn(entity);

        NotificationDto result = service().markAsRead(102L, 7L);

        assertThat(result.requestId()).isNull();
        assertThat(result.isRead()).isTrue();
        assertThat(result.readAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void markAsReadShouldBeIdempotentAndPreserveOriginalReadAt() {
        Instant originalReadAt = Instant.parse("2026-12-18T12:00:00Z");
        NotificationEntity entity = buildNotification(103L, 7L, 55L, true, originalReadAt);
        when(notificationRepository.findById(103L)).thenReturn(Optional.of(entity));

        NotificationDto result = service().markAsRead(103L, 7L);

        assertThat(result.isRead()).isTrue();
        assertThat(result.readAt()).isEqualTo(originalReadAt);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void markAsReadShouldThrow404WhenNotificationNotFound() {
        when(notificationRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().markAsRead(999L, 7L))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void markAsReadShouldThrow403ForForeignNotificationWithoutSaving() {
        NotificationEntity entity = buildNotification(104L, 99L, 55L, false, null);
        when(notificationRepository.findById(104L)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> service().markAsRead(104L, 7L))
                .isInstanceOf(ForbiddenException.class);
        assertThat(entity.isRead()).isFalse();
        assertThat(entity.getReadAt()).isNull();
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void markAllAsReadShouldReturnUpdatedCountAndClockInstant() {
        when(notificationRepository.markAllUnreadAsRead(7L, FIXED_NOW)).thenReturn(4);

        MarkAllNotificationsReadResponse response = service().markAllAsRead(7L);

        assertThat(response.updatedCount()).isEqualTo(4);
        assertThat(response.readAt()).isEqualTo(FIXED_NOW);
        verify(notificationRepository).markAllUnreadAsRead(7L, FIXED_NOW);
    }

    private static NotificationEntity buildNotification(
            Long id,
            Long ownerId,
            Long requestId,
            boolean isRead,
            Instant readAt
    ) {
        UserEntity user = new UserEntity();
        user.setId(ownerId);

        NotificationEntity entity = new NotificationEntity();
        entity.setId(id);
        entity.setUser(user);
        if (requestId != null) {
            RequestEntity request = new RequestEntity();
            request.setId(requestId);
            entity.setRequest(request);
        }
        entity.setNotificationType(NotificationType.NEW_REQUEST);
        entity.setTitle("Title");
        entity.setMessage("Message");
        entity.setRead(isRead);
        entity.setReadAt(readAt);
        entity.setCreatedAt(FIXED_NOW.minusSeconds(300));
        return entity;
    }
}
