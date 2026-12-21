package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.EventDto;
import ru.handoff.dto.EventRequest;
import ru.handoff.entity.EventType;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.EventService;

import java.util.List;

/**
 * Endpoints for viewing and managing calendar events.
 */
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
@Tag(name = "Events", description = "Календарь мероприятий")
public class EventController {

    private final EventService eventService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить список мероприятий с опциональной фильтрацией",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<EventDto> getEvents(
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @RequestParam(required = false) EventType eventType,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return eventService.getEvents(dateFrom, dateTo, eventType, includeArchived, principal);
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить карточку мероприятия",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EventDto getEventById(@PathVariable Long id) {
        return eventService.getEventById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Создать мероприятие",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EventDto createEvent(
            @Valid @RequestBody EventRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return eventService.createEvent(request, principal.id());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Обновить мероприятие",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EventDto updateEvent(
            @PathVariable Long id,
            @Valid @RequestBody EventRequest request
    ) {
        return eventService.updateEvent(id, request);
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Архивировать мероприятие",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EventDto archiveEvent(@PathVariable Long id) {
        return eventService.archiveEvent(id);
    }

    @PostMapping("/{id}/unarchive")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Разархивировать мероприятие",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EventDto unarchiveEvent(@PathVariable Long id) {
        return eventService.unarchiveEvent(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Удалить мероприятие без связанных заявок",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public void deleteEvent(@PathVariable Long id) {
        eventService.deleteEvent(id);
    }
}
