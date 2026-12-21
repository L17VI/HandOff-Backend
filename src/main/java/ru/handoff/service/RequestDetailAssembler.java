package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.AssignedUnitDto;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.RequestEventSummaryDto;
import ru.handoff.dto.RequestExtensionDto;
import ru.handoff.dto.RequestItemDto;
import ru.handoff.dto.RequestStatusHistoryDto;
import ru.handoff.dto.RequestUserSummaryDto;
import ru.handoff.dto.ReturnIssueDto;
import ru.handoff.dto.TaskTypeSummaryDto;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RequestStatusHistoryEntity;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.ReturnIssueRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reusable assembler converting {@link RequestEntity} graphs into {@link RequestDetailDto}
 * payloads without N+1 queries and enforcing status-based {@code assignedUnits} / {@code boxNumber} visibility.
 */
@Component
@RequiredArgsConstructor
public class RequestDetailAssembler {

    static final Set<RequestStatus> UNIT_VISIBILITY_STATUSES = EnumSet.of(
            RequestStatus.APPROVED,
            RequestStatus.ISSUED,
            RequestStatus.OVERDUE,
            RequestStatus.RETURNED,
            RequestStatus.DISPUTE
    );

    static final List<RequestStatus> ACTIVE_QUEUE_STATUSES = List.of(
            RequestStatus.PENDING,
            RequestStatus.APPROVED,
            RequestStatus.ISSUED,
            RequestStatus.OVERDUE
    );

    private final RequestItemRepository requestItemRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final RequestExtensionRepository requestExtensionRepository;
    private final ReturnIssueRepository returnIssueRepository;
    private final RequestStatusHistoryRepository requestStatusHistoryRepository;
    private final EquipmentUnitRepository equipmentUnitRepository;
    private final EquipmentUnitAvailabilityService availabilityService;

    static boolean isEligibleBookableUnit(EquipmentUnitEntity unit) {
        return unit.getConditionStatus() == ConditionStatus.WORKING
                && !unit.isBookingBlocked()
                && !unit.isArchived()
                && unit.getOwnerInfo() != OwnerInfo.EXTERNAL
                && unit.getStorageLocation().getLocationType() != StorageLocationType.EXTERNAL_VENUE;
    }

    /**
     * Assembles a {@link RequestDetailDto} from already-persisted request-creation entities without extra queries.
     */
    public RequestDetailDto assembleCreated(
            RequestEntity request,
            List<RequestItemEntity> items,
            Map<Long, List<EquipmentUnitEntity>> assignedUnitsByItemId,
            boolean inQueue,
            boolean requiresOwnerApproval
    ) {
        return assembleCreated(request, items, assignedUnitsByItemId, List.of(), inQueue, requiresOwnerApproval);
    }

    /**
     * Assembles a {@link RequestDetailDto} from already-persisted request-creation entities without extra queries.
     */
    public RequestDetailDto assembleCreated(
            RequestEntity request,
            List<RequestItemEntity> items,
            Map<Long, List<EquipmentUnitEntity>> assignedUnitsByItemId,
            List<RequestStatusHistoryEntity> statusHistory,
            boolean inQueue,
            boolean requiresOwnerApproval
    ) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(items, "items must not be null");
        Map<Long, List<EquipmentUnitEntity>> safeUnits =
                assignedUnitsByItemId == null ? Map.of() : assignedUnitsByItemId;
        List<RequestStatusHistoryEntity> safeHistory =
                statusHistory == null ? List.of() : statusHistory;

        return buildDto(
                request,
                items,
                safeUnits,
                List.of(),
                List.of(),
                safeHistory,
                inQueue,
                requiresOwnerApproval
        );
    }

    @Transactional(readOnly = true)
    public RequestDetailDto assemble(RequestEntity request) {
        Objects.requireNonNull(request, "request must not be null");
        return assembleAll(List.of(request)).getFirst();
    }

    @Transactional(readOnly = true)
    public List<RequestDetailDto> assembleAll(List<RequestEntity> requests) {
        Objects.requireNonNull(requests, "requests must not be null");
        if (requests.isEmpty()) {
            return List.of();
        }

        List<Long> requestIds = requests.stream()
                .map(RequestEntity::getId)
                .toList();

        List<RequestItemEntity> allItems = requestItemRepository.findByRequestIdInOrderByIdAsc(requestIds);
        Map<Long, List<RequestItemEntity>> itemsByRequestId = allItems.stream()
                .collect(Collectors.groupingBy(item -> item.getRequest().getId()));

        Set<Long> requestsWithVisibleUnits = requests.stream()
                .filter(r -> UNIT_VISIBILITY_STATUSES.contains(r.getStatus()))
                .map(RequestEntity::getId)
                .collect(Collectors.toSet());

        List<Long> visibleItemIds = allItems.stream()
                .filter(item -> requestsWithVisibleUnits.contains(item.getRequest().getId()))
                .map(RequestItemEntity::getId)
                .toList();

        Map<Long, List<EquipmentUnitEntity>> unitsByItemId = new HashMap<>();
        if (!visibleItemIds.isEmpty()) {
            List<RequestItemUnitEntity> itemUnits =
                    requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(visibleItemIds);
            for (RequestItemUnitEntity itemUnit : itemUnits) {
                unitsByItemId
                        .computeIfAbsent(itemUnit.getRequestItem().getId(), ignored -> new ArrayList<>())
                        .add(itemUnit.getUnit());
            }
        }

        Map<Long, List<RequestExtensionEntity>> extensionsByRequestId =
                requestExtensionRepository.findByRequestIdInOrderByIdAsc(requestIds).stream()
                        .collect(Collectors.groupingBy(ext -> ext.getRequest().getId()));

        Map<Long, List<ReturnIssueEntity>> returnIssuesByRequestId =
                returnIssueRepository.findByRequestIdInOrderByIdAsc(requestIds).stream()
                        .collect(Collectors.groupingBy(issue -> issue.getRequest().getId()));

        Map<Long, List<RequestStatusHistoryEntity>> statusHistoryByRequestId =
                requestStatusHistoryRepository.findByRequestIdInOrderByChangedAtAscIdAsc(requestIds).stream()
                        .collect(Collectors.groupingBy(h -> h.getRequest().getId()));

        Map<Long, List<EquipmentUnitEntity>> workingUnitsByModelId = loadWorkingUnitsForPendingRequests(
                requests, itemsByRequestId);
        Map<TimeWindow, Set<Long>> occupiedUnitsCache = new HashMap<>();

        List<RequestDetailDto> dtos = new ArrayList<>(requests.size());
        for (RequestEntity request : requests) {
            List<RequestItemEntity> items = itemsByRequestId.getOrDefault(request.getId(), List.of());
            List<RequestExtensionEntity> extensions =
                    extensionsByRequestId.getOrDefault(request.getId(), List.of());
            List<ReturnIssueEntity> returnIssues =
                    returnIssuesByRequestId.getOrDefault(request.getId(), List.of());
            List<RequestStatusHistoryEntity> statusHistory =
                    statusHistoryByRequestId.getOrDefault(request.getId(), List.of());

            boolean inQueue = false;
            boolean requiresOwnerApproval;
            if (request.getStatus() == RequestStatus.PENDING) {
                Set<Long> modelIds = items.stream()
                        .map(item -> item.getModel().getId())
                        .collect(Collectors.toCollection(LinkedHashSet::new));
                inQueue = !modelIds.isEmpty() && requestItemRepository.existsOverlappingRequestForModelsExcluding(
                        modelIds,
                        ACTIVE_QUEUE_STATUSES,
                        request.getStartDate(),
                        request.getEndDate(),
                        request.getId()
                );
                Set<Long> occupiedUnitIds = occupiedUnitsCache.computeIfAbsent(
                        new TimeWindow(request.getStartDate(), request.getEndDate()),
                        w -> availabilityService.findOccupiedUnitIds(w.start(), w.end())
                );
                requiresOwnerApproval = hasAvailablePersonalAdminUnit(modelIds, workingUnitsByModelId, occupiedUnitIds);
            } else {
                requiresOwnerApproval = hasAssignedPersonalAdminUnit(items, unitsByItemId);
            }

            dtos.add(buildDto(
                    request,
                    items,
                    unitsByItemId,
                    extensions,
                    returnIssues,
                    statusHistory,
                    inQueue,
                    requiresOwnerApproval
            ));
        }
        return dtos;
    }

    private Map<Long, List<EquipmentUnitEntity>> loadWorkingUnitsForPendingRequests(
            List<RequestEntity> requests,
            Map<Long, List<RequestItemEntity>> itemsByRequestId
    ) {
        Set<Long> pendingModelIds = new LinkedHashSet<>();
        for (RequestEntity request : requests) {
            if (request.getStatus() == RequestStatus.PENDING) {
                for (RequestItemEntity item : itemsByRequestId.getOrDefault(request.getId(), List.of())) {
                    pendingModelIds.add(item.getModel().getId());
                }
            }
        }
        if (pendingModelIds.isEmpty()) {
            return Map.of();
        }
        return equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(pendingModelIds).stream()
                .collect(Collectors.groupingBy(unit -> unit.getModel().getId()));
    }

    private static boolean hasAvailablePersonalAdminUnit(
            Set<Long> modelIds,
            Map<Long, List<EquipmentUnitEntity>> workingUnitsByModelId,
            Set<Long> occupiedUnitIds
    ) {
        for (Long modelId : modelIds) {
            for (EquipmentUnitEntity unit : workingUnitsByModelId.getOrDefault(modelId, List.of())) {
                if (isEligibleBookableUnit(unit)
                        && !occupiedUnitIds.contains(unit.getId())
                        && unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasAssignedPersonalAdminUnit(
            List<RequestItemEntity> items,
            Map<Long, List<EquipmentUnitEntity>> unitsByItemId
    ) {
        for (RequestItemEntity item : items) {
            for (EquipmentUnitEntity unit : unitsByItemId.getOrDefault(item.getId(), List.of())) {
                if (unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN) {
                    return true;
                }
            }
        }
        return false;
    }

    private static RequestDetailDto buildDto(
            RequestEntity request,
            List<RequestItemEntity> items,
            Map<Long, List<EquipmentUnitEntity>> unitsByItemId,
            List<RequestExtensionEntity> extensions,
            List<ReturnIssueEntity> returnIssues,
            List<RequestStatusHistoryEntity> statusHistory,
            boolean inQueue,
            boolean requiresOwnerApproval
    ) {
        boolean revealAssignedUnits = UNIT_VISIBILITY_STATUSES.contains(request.getStatus());

        List<RequestItemDto> itemDtos = new ArrayList<>(items.size());
        for (RequestItemEntity item : items) {
            List<AssignedUnitDto> assignedUnitDtos = List.of();
            if (revealAssignedUnits) {
                List<EquipmentUnitEntity> assigned = unitsByItemId.getOrDefault(item.getId(), List.of());
                if (!assigned.isEmpty()) {
                    assignedUnitDtos = assigned.stream()
                            .map(AssignedUnitDto::from)
                            .toList();
                }
            }
            itemDtos.add(RequestItemDto.from(item, assignedUnitDtos));
        }

        List<RequestExtensionDto> extensionDtos = extensions.stream()
                .map(RequestExtensionDto::from)
                .toList();

        List<ReturnIssueDto> returnIssueDtos = returnIssues.stream()
                .map(ReturnIssueDto::from)
                .toList();

        List<RequestStatusHistoryDto> statusHistoryDtos = statusHistory.stream()
                .map(RequestStatusHistoryDto::from)
                .toList();

        boolean isReturnVerified = request.getStatus() == RequestStatus.RETURNED
                && request.getReceivedByUserId() != null;

        return new RequestDetailDto(
                request.getId(),
                RequestUserSummaryDto.from(request.getUser()),
                request.getEvent() != null ? RequestEventSummaryDto.from(request.getEvent()) : null,
                request.getTaskType() != null ? TaskTypeSummaryDto.from(request.getTaskType()) : null,
                request.getPurpose(),
                request.getUsageLocation(),
                request.getUsageBuilding(),
                request.getUsageLocationType(),
                request.getStartDate(),
                request.getEndDate(),
                request.getStatus(),
                inQueue,
                requiresOwnerApproval,
                request.isHasPendingExtension(),
                isReturnVerified,
                request.getReviewedByUserId(),
                request.getReviewedAt(),
                request.getRejectionReason(),
                request.getActualIssuedAt(),
                request.getIssuedByUserId(),
                request.getActualReturnedAt(),
                request.getReceivedByUserId(),
                request.getCreatedAt(),
                itemDtos,
                extensionDtos,
                returnIssueDtos,
                statusHistoryDtos
        );
    }

    private record TimeWindow(Instant start, Instant end) {
    }
}
