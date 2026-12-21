package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.ApproveRequestRequest;
import ru.handoff.dto.CreateExtensionRequest;
import ru.handoff.dto.CreateRequestRequest;
import ru.handoff.dto.RejectRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.RequestStatusHistoryDto;
import ru.handoff.dto.ResolveReturnIssueRequest;
import ru.handoff.dto.ReturnRequestRequest;
import ru.handoff.dto.VerifyReturnRequest;
import ru.handoff.entity.RequestStatus;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.RequestCancellationAndExtensionService;
import ru.handoff.service.RequestHandoverService;
import ru.handoff.service.RequestReadService;
import ru.handoff.service.RequestReviewService;
import ru.handoff.service.RequestService;

import java.util.List;

/**
 * Endpoints for equipment booking request creation, reading, and lifecycle operations.
 */
@RestController
@RequestMapping("/api/v1/requests")
@RequiredArgsConstructor
@Tag(name = "Requests", description = "Заявки на бронирование, выдачу и возврат оборудования")
public class RequestController {

    private final RequestService requestService;
    private final RequestReadService requestReadService;
    private final RequestReviewService requestReviewService;
    private final RequestHandoverService requestHandoverService;
    private final RequestCancellationAndExtensionService requestCancellationAndExtensionService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить список заявок с фильтрацией по роли и параметрам",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<RequestDetailDto> getRequests(
            @RequestParam(required = false) Boolean mine,
            @RequestParam(required = false) RequestStatus status,
            @RequestParam(required = false) Long taskTypeId,
            @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) Boolean needsReturnVerification,
            @RequestParam(required = false) Boolean hasPendingExtension,
            @RequestParam(required = false) Long modelId,
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestReadService.getRequests(
                mine, status, taskTypeId, eventId, needsReturnVerification,
                hasPendingExtension, modelId, dateFrom, dateTo, principal);
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить детальную карточку заявки",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto getRequestById(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestReadService.getRequestById(id, principal);
    }

    @GetMapping("/{id}/history")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить полную хронологическую историю смены статусов заявки",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<RequestStatusHistoryDto> getRequestHistory(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestReadService.getRequestHistory(id, principal);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('STUDENT', 'CURATOR', 'ADMIN')")
    @Operation(
            summary = "Создать заявку на бронирование оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto createRequest(
            @Valid @RequestBody CreateRequestRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestService.createRequest(request, principal.id());
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR', 'EVENT_CURATOR')")
    @Operation(
            summary = "Одобрить заявку и зарезервировать физические экземпляры",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto approveRequest(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ApproveRequestRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestReviewService.approveRequest(id, request, principal);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR', 'EVENT_CURATOR')")
    @Operation(
            summary = "Отклонить заявку с указанием причины",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto rejectRequest(
            @PathVariable Long id,
            @Valid @RequestBody RejectRequestRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestReviewService.rejectRequest(id, request, principal);
    }

    @PostMapping("/{id}/pickup")
    @PreAuthorize("hasAnyRole('STUDENT', 'CURATOR', 'ADMIN', 'EVENT_CURATOR')")
    @Operation(
            summary = "Зафиксировать физическую выдачу оборудования по одобренной заявке",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto pickupRequest(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestHandoverService.pickupRequest(id, principal);
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Зафиксировать возврат оборудования инициатором заявки",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto returnRequest(
            @PathVariable Long id,
            @Valid @RequestBody ReturnRequestRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestHandoverService.returnRequest(id, request, principal);
    }

    @PostMapping("/{id}/verify-return")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR', 'EVENT_CURATOR')")
    @Operation(
            summary = "Провести физическую проверку возвращённой коробки сотрудником",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto verifyReturn(
            @PathVariable Long id,
            @Valid @RequestBody VerifyReturnRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestHandoverService.verifyReturn(id, request, principal);
    }

    @PatchMapping("/{id}/issues/{issueId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Зафиксировать итог урегулирования инцидента возврата (только ADMIN)",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto resolveReturnIssue(
            @PathVariable Long id,
            @PathVariable Long issueId,
            @Valid @RequestBody ResolveReturnIssueRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestHandoverService.resolveReturnIssue(id, issueId, request, principal);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('STUDENT', 'CURATOR', 'ADMIN', 'EVENT_CURATOR')")
    @Operation(
            summary = "Отменить заявку в статусе PENDING или APPROVED с освобождением резерва",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto cancelRequest(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestCancellationAndExtensionService.cancelRequest(id, principal);
    }

    @PostMapping("/{id}/extensions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Запросить продление срока бронирования (для выданных или просроченных заявок)",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto createExtension(
            @PathVariable Long id,
            @Valid @RequestBody CreateExtensionRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestCancellationAndExtensionService.createExtension(id, request, principal);
    }

    @PostMapping("/{id}/extensions/{extensionId}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR', 'EVENT_CURATOR')")
    @Operation(
            summary = "Одобрить запрос на продление срока бронирования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto approveExtension(
            @PathVariable Long id,
            @PathVariable Long extensionId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestCancellationAndExtensionService.approveExtension(id, extensionId, principal);
    }

    @PostMapping("/{id}/extensions/{extensionId}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR', 'EVENT_CURATOR')")
    @Operation(
            summary = "Отклонить запрос на продление срока бронирования с указанием причины",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public RequestDetailDto rejectExtension(
            @PathVariable Long id,
            @PathVariable Long extensionId,
            @Valid @RequestBody RejectRequestRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return requestCancellationAndExtensionService.rejectExtension(id, extensionId, request, principal);
    }
}
