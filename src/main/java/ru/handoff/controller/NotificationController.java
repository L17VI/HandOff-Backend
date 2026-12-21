package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.MarkAllNotificationsReadResponse;
import ru.handoff.dto.NotificationDto;
import ru.handoff.dto.NotificationPageDto;
import ru.handoff.dto.NotificationStreamTicketDto;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.NotificationService;
import ru.handoff.service.NotificationSseService;

/**
 * Endpoints for reading and marking the current user's web notifications as read.
 */
@RestController
@Validated
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Notifications", description = "Web-уведомления пользователя")
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationSseService notificationSseService;

    @PostMapping("/stream-ticket")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Выпустить одноразовый тикет для подключения к SSE-потоку уведомлений",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public NotificationStreamTicketDto issueStreamTicket(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return notificationSseService.issueTicket(principal.id());
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @SecurityRequirements
    @Operation(summary = "Подключиться к SSE-потоку уведомлений по одноразовому тикету")
    public SseEmitter streamNotifications(
            @RequestParam(name = "ticket", required = false) String ticket
    ) {
        return notificationSseService.subscribe(ticket);
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить список уведомлений текущего пользователя",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public NotificationPageDto getNotifications(
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return notificationService.getNotifications(principal.id(), unreadOnly, page, size);
    }

    @PatchMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Отметить уведомление прочитанным (только владелец)",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public NotificationDto markAsRead(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return notificationService.markAsRead(id, principal.id());
    }

    @PostMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Отметить все непрочитанные уведомления текущего пользователя прочитанными",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public MarkAllNotificationsReadResponse markAllAsRead(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return notificationService.markAllAsRead(principal.id());
    }
}
