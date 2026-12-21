package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.handoff.config.NotificationSseProperties;
import ru.handoff.dto.NotificationDto;
import ru.handoff.dto.NotificationStreamTicketDto;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.ApiException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.UserRepository;
import ru.handoff.security.PasswordMarkers;
import ru.handoff.security.TokenHashSupport;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages short-lived single-use SSE stream tickets and active per-user {@link SseEmitter} connections.
 * Never logs raw ticket values.
 */
@Slf4j
@Service
public class NotificationSseService {

    static final int MAX_PENDING_TICKETS = 10_000;
    private static final String INVALID_TICKET_MESSAGE = "Invalid or expired stream ticket";

    private record StreamTicket(Long userId, Instant expiresAt) {
    }

    private final NotificationSseProperties properties;
    private final UserRepository userRepository;
    private final Clock clock;

    private final ConcurrentHashMap<String, StreamTicket> pendingTickets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> activeEmitters = new ConcurrentHashMap<>();

    @Autowired
    public NotificationSseService(NotificationSseProperties properties, UserRepository userRepository) {
        this(properties, userRepository, Clock.systemUTC());
    }

    NotificationSseService(
            NotificationSseProperties properties,
            UserRepository userRepository,
            Clock clock
    ) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Issues a short-lived single-use opaque ticket stored strictly by its SHA-256 hash.
     */
    public NotificationStreamTicketDto issueTicket(Long userId) {
        if (userId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Instant now = clock.instant();
        purgeExpiredTicketsIfNeeded(now);
        if (pendingTickets.size() >= MAX_PENDING_TICKETS) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many pending notification stream tickets");
        }

        String rawTicket = TokenHashSupport.generateOpaqueToken();
        String ticketHash = TokenHashSupport.sha256Hex(rawTicket);
        Instant expiresAt = now.plusSeconds(properties.getTicketTtlSeconds());
        pendingTickets.put(ticketHash, new StreamTicket(userId, expiresAt));
        return new NotificationStreamTicketDto(rawTicket, expiresAt);
    }

    /**
     * Consumes a single-use ticket atomically and opens a new SSE stream for the ticket owner.
     */
    public SseEmitter subscribe(String rawTicket) {
        if (rawTicket == null || rawTicket.isBlank()) {
            throw new UnauthorizedException(INVALID_TICKET_MESSAGE);
        }

        String ticketHash = TokenHashSupport.sha256Hex(rawTicket.trim());
        StreamTicket ticket = pendingTickets.remove(ticketHash);
        Instant now = clock.instant();
        if (ticket == null || !ticket.expiresAt().isAfter(now)) {
            throw new UnauthorizedException(INVALID_TICKET_MESSAGE);
        }

        UserEntity user = userRepository.findById(ticket.userId()).orElse(null);
        if (user == null || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            throw new UnauthorizedException("Authentication is invalid for this account");
        }
        if (!user.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }

        Long userId = user.getId();
        SseEmitter emitter = createEmitter(properties.getEmitterTimeoutMs());
        emitter.onCompletion(() -> removeEmitter(userId, emitter));
        emitter.onTimeout(() -> {
            removeEmitter(userId, emitter);
            safeComplete(emitter);
        });
        emitter.onError(ex -> removeEmitter(userId, emitter));

        List<SseEmitter> evicted = registerEmitter(userId, emitter);
        for (SseEmitter oldEmitter : evicted) {
            safeComplete(oldEmitter);
        }

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("status", "connected")));
        } catch (IOException | IllegalStateException ex) {
            removeEmitter(userId, emitter);
            safeComplete(emitter);
            log.debug("Failed to send initial SSE connected event for user {}: {}", userId, ex.getMessage());
        }

        return emitter;
    }

    /**
     * Broadcasts a notification event to all active SSE connections of the specified user.
     * Failures on dead emitters are swallowed so business operations are never disrupted.
     */
    public void publishNotification(Long userId, NotificationDto notification) {
        if (userId == null || notification == null) {
            return;
        }
        CopyOnWriteArrayList<SseEmitter> emitters = activeEmitters.get(userId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }

        SseEmitter.SseEventBuilder eventBuilder = SseEmitter.event()
                .name("notification")
                .data(notification);
        if (notification.id() != null) {
            eventBuilder.id(String.valueOf(notification.id()));
        }

        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(eventBuilder);
            } catch (IOException | IllegalStateException ex) {
                removeEmitter(userId, emitter);
                safeComplete(emitter);
                log.debug("Removed stale SSE emitter for user {}: {}", userId, ex.getMessage());
            }
        }
    }

    protected SseEmitter createEmitter(long timeoutMs) {
        return new SseEmitter(timeoutMs);
    }

    int getActiveConnectionCount(Long userId) {
        CopyOnWriteArrayList<SseEmitter> emitters = activeEmitters.get(userId);
        return emitters == null ? 0 : emitters.size();
    }

    int getPendingTicketCount() {
        return pendingTickets.size();
    }

    void putPendingTicketForTest(String rawTicket, Long userId, Instant expiresAt) {
        pendingTickets.put(TokenHashSupport.sha256Hex(rawTicket), new StreamTicket(userId, expiresAt));
    }

    private void purgeExpiredTicketsIfNeeded(Instant now) {
        if (pendingTickets.size() >= MAX_PENDING_TICKETS) {
            pendingTickets.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
        }
    }

    private List<SseEmitter> registerEmitter(Long userId, SseEmitter emitter) {
        List<SseEmitter> evicted = new ArrayList<>();
        int maxConnections = properties.getMaxConnectionsPerUser();
        activeEmitters.compute(userId, (key, existing) -> {
            CopyOnWriteArrayList<SseEmitter> list = existing != null ? existing : new CopyOnWriteArrayList<>();
            while (list.size() >= maxConnections) {
                SseEmitter oldest = list.remove(0);
                evicted.add(oldest);
            }
            list.add(emitter);
            return list;
        });
        return evicted;
    }

    private void removeEmitter(Long userId, SseEmitter emitter) {
        activeEmitters.computeIfPresent(userId, (key, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    private static void safeComplete(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (RuntimeException ignored) {
            // Emitter is already completed or closed.
        }
    }
}
