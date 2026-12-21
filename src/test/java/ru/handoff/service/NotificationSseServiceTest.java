package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.handoff.config.NotificationSseProperties;
import ru.handoff.dto.NotificationDto;
import ru.handoff.dto.NotificationStreamTicketDto;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.ApiException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.UserRepository;
import ru.handoff.security.PasswordMarkers;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationSseServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-20T12:00:00Z");

    @Mock
    private UserRepository userRepository;

    private NotificationSseProperties properties;
    private MutableClock clock;
    private Deque<SseEmitter> emitterQueue;
    private NotificationSseService service;

    @BeforeEach
    void setUp() {
        properties = new NotificationSseProperties();
        properties.setTicketTtlSeconds(30L);
        properties.setEmitterTimeoutMs(60_000L);
        properties.setMaxConnectionsPerUser(2);

        clock = new MutableClock(BASE_TIME);
        emitterQueue = new ArrayDeque<>();
        service = new NotificationSseService(properties, userRepository, clock) {
            @Override
            protected SseEmitter createEmitter(long timeoutMs) {
                SseEmitter next = emitterQueue.pollFirst();
                return next != null ? next : super.createEmitter(timeoutMs);
            }
        };
    }

    @Test
    void issueTicketShouldMaskRawValueInToStringAndConsumeOnceOnSubscribe() {
        UserEntity user = activeUser(10L);
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        NotificationStreamTicketDto issued = service.issueTicket(10L);
        assertThat(issued.ticket()).isNotBlank();
        assertThat(issued.expiresAt()).isEqualTo(BASE_TIME.plusSeconds(30));
        assertThat(issued.toString())
                .contains("ticket=***")
                .doesNotContain(issued.ticket());

        SseEmitter emitter = service.subscribe(issued.ticket());
        assertThat(emitter).isNotNull();
        assertThat(service.getActiveConnectionCount(10L)).isEqualTo(1);
        assertThat(service.getPendingTicketCount()).isZero();

        assertThatThrownBy(() -> service.subscribe(issued.ticket()))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Invalid or expired stream ticket");
    }

    @Test
    void subscribeShouldRejectExpiredTicket() {
        NotificationStreamTicketDto issued = service.issueTicket(10L);
        clock.advanceSeconds(30L);

        assertThatThrownBy(() -> service.subscribe(issued.ticket()))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Invalid or expired stream ticket");
        assertThat(service.getPendingTicketCount()).isZero();
    }

    @Test
    void subscribeShouldRejectNullBlankAndUnknownTickets() {
        assertThatThrownBy(() -> service.subscribe(null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.subscribe("   "))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.subscribe("non-existent-ticket"))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void subscribeShouldRejectInactiveMissingAndDisabledUsers() {
        UserEntity inactive = activeUser(11L);
        inactive.setActive(false);
        when(userRepository.findById(11L)).thenReturn(Optional.of(inactive));
        NotificationStreamTicketDto inactiveTicket = service.issueTicket(11L);
        assertThatThrownBy(() -> service.subscribe(inactiveTicket.ticket()))
                .isInstanceOf(ForbiddenException.class);

        when(userRepository.findById(12L)).thenReturn(Optional.empty());
        NotificationStreamTicketDto missingTicket = service.issueTicket(12L);
        assertThatThrownBy(() -> service.subscribe(missingTicket.ticket()))
                .isInstanceOf(UnauthorizedException.class);

        UserEntity disabled = activeUser(13L);
        disabled.setPasswordHash(PasswordMarkers.DISABLED_PASSWORD_HASH);
        when(userRepository.findById(13L)).thenReturn(Optional.of(disabled));
        NotificationStreamTicketDto disabledTicket = service.issueTicket(13L);
        assertThatThrownBy(() -> service.subscribe(disabledTicket.ticket()))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void subscribeShouldCompleteOldestEmitterWhenMaxConnectionsPerUserExceeded() {
        UserEntity user = activeUser(20L);
        when(userRepository.findById(20L)).thenReturn(Optional.of(user));

        SseEmitter e1 = mock(SseEmitter.class);
        SseEmitter e2 = mock(SseEmitter.class);
        SseEmitter e3 = mock(SseEmitter.class);
        emitterQueue.add(e1);
        emitterQueue.add(e2);
        emitterQueue.add(e3);

        service.subscribe(service.issueTicket(20L).ticket());
        service.subscribe(service.issueTicket(20L).ticket());
        assertThat(service.getActiveConnectionCount(20L)).isEqualTo(2);
        verify(e1, never()).complete();

        service.subscribe(service.issueTicket(20L).ticket());
        assertThat(service.getActiveConnectionCount(20L)).isEqualTo(2);
        verify(e1).complete();
        verify(e2, never()).complete();
        verify(e3, never()).complete();
    }

    @Test
    void publishNotificationShouldTargetOnlyOwnerAndRemoveDeadEmitterWithoutThrowing() throws Exception {
        UserEntity owner = activeUser(30L);
        UserEntity other = activeUser(31L);
        when(userRepository.findById(30L)).thenReturn(Optional.of(owner));
        when(userRepository.findById(31L)).thenReturn(Optional.of(other));

        SseEmitter deadOwnerEmitter = mock(SseEmitter.class);
        SseEmitter healthyOwnerEmitter = mock(SseEmitter.class);
        SseEmitter otherUserEmitter = mock(SseEmitter.class);
        emitterQueue.add(deadOwnerEmitter);
        emitterQueue.add(healthyOwnerEmitter);
        emitterQueue.add(otherUserEmitter);

        service.subscribe(service.issueTicket(30L).ticket());
        service.subscribe(service.issueTicket(30L).ticket());
        service.subscribe(service.issueTicket(31L).ticket());

        doThrow(new IOException("Client disconnected"))
                .when(deadOwnerEmitter).send(any(SseEmitter.SseEventBuilder.class));

        NotificationDto dto = new NotificationDto(
                99L, 42L, NotificationType.REQUEST_APPROVED, "Approved", "Body", false, null, BASE_TIME);

        assertThatNoException().isThrownBy(() -> service.publishNotification(30L, dto));

        // 1 connected event + 1 failed notification send
        verify(deadOwnerEmitter, times(2)).send(any(SseEmitter.SseEventBuilder.class));
        verify(deadOwnerEmitter).complete();
        // 1 connected event + 1 delivered notification send
        verify(healthyOwnerEmitter, times(2)).send(any(SseEmitter.SseEventBuilder.class));
        // Only the initial connected event for the unrelated user
        verify(otherUserEmitter, times(1)).send(any(SseEmitter.SseEventBuilder.class));
        assertThat(service.getActiveConnectionCount(30L)).isEqualTo(1);
        assertThat(service.getActiveConnectionCount(31L)).isEqualTo(1);
    }

    @Test
    void issueTicketShouldRejectWhenPendingLimitReachedWithActiveTickets() {
        Instant futureExpiry = BASE_TIME.plusSeconds(30L);
        for (int i = 0; i < NotificationSseService.MAX_PENDING_TICKETS; i++) {
            service.putPendingTicketForTest("ticket-" + i, 100L, futureExpiry);
        }

        assertThatThrownBy(() -> service.issueTicket(100L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    private static UserEntity activeUser(Long id) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setEmail("user" + id + "@handoff.local");
        user.setFullName("User " + id);
        user.setPasswordHash("$2a$10$examplevalidhashvalueforunittest000000000000000000000");
        user.setActive(true);
        return user;
    }

    private static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(now -> now.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
