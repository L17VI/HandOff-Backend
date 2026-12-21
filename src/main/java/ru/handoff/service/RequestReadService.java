package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.RequestStatusHistoryDto;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RequestSpecifications;
import ru.handoff.repository.RequestSpecifications.VisibilityMode;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Read-side service handling role-scoped request listing, queue priority sorting,
 * filtering, and single-request IDOR-protected retrieval.
 */
@Service
@RequiredArgsConstructor
public class RequestReadService {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id")
    );

    private final RequestRepository requestRepository;
    private final RequestStatusHistoryRepository requestStatusHistoryRepository;
    private final BookingSettingRepository bookingSettingRepository;
    private final RequestDetailAssembler requestDetailAssembler;

    @Transactional(readOnly = true)
    public List<RequestDetailDto> getRequests(
            Boolean mine,
            RequestStatus status,
            Long taskTypeId,
            Long eventId,
            Boolean needsReturnVerification,
            Boolean hasPendingExtension,
            Long modelId,
            String rawDateFrom,
            String rawDateTo,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        VisibilityScope scope = resolveVisibilityScope(mine, principal);

        validateOptionalPositiveId(taskTypeId, "taskTypeId");
        validateOptionalPositiveId(eventId, "eventId");
        validateOptionalPositiveId(modelId, "modelId");

        Instant dateFrom = DateTimeInputParser.parseOptionalRangeStart(rawDateFrom, "dateFrom");
        Instant dateTo = DateTimeInputParser.parseOptionalRangeEnd(rawDateTo, "dateTo");
        if (dateFrom != null && dateTo != null && dateTo.isBefore(dateFrom)) {
            throw new BadRequestException("dateTo must not be before dateFrom");
        }

        Specification<RequestEntity> spec = RequestSpecifications.withFilters(
                scope.mode(),
                principal.id(),
                scope.assignedEventIds(),
                status,
                taskTypeId,
                eventId,
                needsReturnVerification,
                hasPendingExtension,
                modelId,
                dateFrom,
                dateTo
        );

        List<RequestEntity> requests = requestRepository.findAll(spec, DEFAULT_SORT);
        if (requests.isEmpty()) {
            return List.of();
        }

        if (status == RequestStatus.PENDING) {
            List<String> priorityOrder =
                    EffectiveBookingLimitsResolver.loadTaskTypePriorityOrder(bookingSettingRepository);
            requests = sortPendingQueue(requests, priorityOrder);
        }

        return requestDetailAssembler.assembleAll(requests);
    }

    @Transactional(readOnly = true)
    public RequestDetailDto getRequestById(Long id, AuthenticatedUserPrincipal principal) {
        RequestEntity request = loadAccessibleRequest(id, principal);
        return requestDetailAssembler.assemble(request);
    }

    @Transactional(readOnly = true)
    public List<RequestStatusHistoryDto> getRequestHistory(Long id, AuthenticatedUserPrincipal principal) {
        loadAccessibleRequest(id, principal);
        return requestStatusHistoryRepository.findByRequestIdInOrderByChangedAtAscIdAsc(List.of(id)).stream()
                .map(RequestStatusHistoryDto::from)
                .toList();
    }

    private RequestEntity loadAccessibleRequest(Long id, AuthenticatedUserPrincipal principal) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (id == null || id <= 0) {
            throw new BadRequestException("Request id must be a positive number");
        }

        RequestEntity request = requestRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + id + " was not found"));

        if (!hasReadAccess(request, principal)) {
            throw new ForbiddenException("You do not have access to this request");
        }
        return request;
    }

    private static VisibilityScope resolveVisibilityScope(Boolean mine, AuthenticatedUserPrincipal principal) {
        if (principal.roles().isEmpty()) {
            throw new ForbiddenException("Access denied");
        }

        boolean isAdminOrCurator = principal.hasRole(RoleCode.ADMIN) || principal.hasRole(RoleCode.CURATOR);
        if (isAdminOrCurator) {
            VisibilityMode mode = Boolean.TRUE.equals(mine) ? VisibilityMode.OWN_ONLY : VisibilityMode.ALL;
            return new VisibilityScope(mode, Set.of());
        }

        if (principal.hasRole(RoleCode.EVENT_CURATOR)) {
            Set<Long> assignedEventIds = principal.roles().stream()
                    .filter(grant -> grant.code() == RoleCode.EVENT_CURATOR && grant.eventId() != null)
                    .map(ActiveRoleGrant::eventId)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            VisibilityMode mode = Boolean.TRUE.equals(mine) || assignedEventIds.isEmpty()
                    ? VisibilityMode.OWN_ONLY
                    : VisibilityMode.OWN_OR_ASSIGNED_EVENTS;
            return new VisibilityScope(mode, assignedEventIds);
        }

        if (principal.hasRole(RoleCode.STUDENT)) {
            if (Boolean.FALSE.equals(mine)) {
                throw new ForbiddenException("Students can only view their own requests");
            }
            return new VisibilityScope(VisibilityMode.OWN_ONLY, Set.of());
        }

        throw new ForbiddenException("Access denied");
    }

    private static boolean hasReadAccess(RequestEntity request, AuthenticatedUserPrincipal principal) {
        if (request.getUser() != null && principal.id().equals(request.getUser().getId())) {
            return true;
        }
        if (principal.hasRole(RoleCode.ADMIN) || principal.hasRole(RoleCode.CURATOR)) {
            return true;
        }
        return request.getEvent() != null && principal.hasEventCuratorAccess(request.getEvent().getId());
    }

    private static void validateOptionalPositiveId(Long id, String fieldName) {
        if (id != null && id <= 0) {
            throw new BadRequestException(fieldName + " must be a positive number");
        }
    }

    private static List<RequestEntity> sortPendingQueue(List<RequestEntity> requests, List<String> priorityOrder) {
        Map<String, Integer> rankByCode = new HashMap<>(priorityOrder.size());
        for (int i = 0; i < priorityOrder.size(); i++) {
            rankByCode.putIfAbsent(priorityOrder.get(i).toUpperCase(Locale.ROOT), i);
        }

        List<RequestEntity> sorted = new ArrayList<>(requests);
        sorted.sort(Comparator
                .comparingInt((RequestEntity r) -> resolvePriorityRank(r, rankByCode))
                .thenComparing(RequestEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(RequestEntity::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        return sorted;
    }

    private static int resolvePriorityRank(RequestEntity request, Map<String, Integer> rankByCode) {
        if (request.getTaskType() == null || request.getTaskType().getCode() == null) {
            return Integer.MAX_VALUE;
        }
        String code = request.getTaskType().getCode().trim().toUpperCase(Locale.ROOT);
        return rankByCode.getOrDefault(code, Integer.MAX_VALUE);
    }

    private record VisibilityScope(VisibilityMode mode, Set<Long> assignedEventIds) {
    }
}
