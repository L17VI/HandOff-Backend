package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.ApproveRequestRequest;
import ru.handoff.dto.RejectRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.UnitAssignmentRequest;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Staff review service handling request approval (manual or automatic unit assignment
 * with competing {@code PENDING} auto-rejection) and request rejection.
 */
@Service
public class RequestReviewService {

    static final String AUTO_REJECT_RESERVED_REASON = "Оборудование зарезервировано по другой заявке";
    private static final int MAX_REJECTION_REASON_LENGTH = 2000;

    private static final Comparator<EquipmentUnitEntity> AUTO_SELECT_UNIT_ORDER = Comparator
            .comparingInt((EquipmentUnitEntity u) ->
                    u.getStorageLocation().getLocationType() == StorageLocationType.AUDITORIUM ? 0 : 1)
            .thenComparingInt(u -> u.getOwnerInfo() != OwnerInfo.PERSONAL_ADMIN ? 0 : 1)
            .thenComparing(EquipmentUnitEntity::getId);

    private final RequestRepository requestRepository;
    private final RequestItemRepository requestItemRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final EquipmentModelRepository equipmentModelRepository;
    private final EquipmentUnitRepository equipmentUnitRepository;
    private final EquipmentUnitAvailabilityService availabilityService;
    private final NotificationDispatchService notificationDispatchService;
    private final RequestStatusHistoryService requestStatusHistoryService;
    private final RequestDetailAssembler requestDetailAssembler;
    private final Clock clock;

    @Autowired
    public RequestReviewService(
            RequestRepository requestRepository,
            RequestItemRepository requestItemRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            EquipmentModelRepository equipmentModelRepository,
            EquipmentUnitRepository equipmentUnitRepository,
            EquipmentUnitAvailabilityService availabilityService,
            NotificationDispatchService notificationDispatchService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler
    ) {
        this(
                requestRepository,
                requestItemRepository,
                requestItemUnitRepository,
                equipmentModelRepository,
                equipmentUnitRepository,
                availabilityService,
                notificationDispatchService,
                requestStatusHistoryService,
                requestDetailAssembler,
                Clock.systemUTC()
        );
    }

    RequestReviewService(
            RequestRepository requestRepository,
            RequestItemRepository requestItemRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            EquipmentModelRepository equipmentModelRepository,
            EquipmentUnitRepository equipmentUnitRepository,
            EquipmentUnitAvailabilityService availabilityService,
            NotificationDispatchService notificationDispatchService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler,
            Clock clock
    ) {
        this.requestRepository = Objects.requireNonNull(requestRepository, "requestRepository must not be null");
        this.requestItemRepository = Objects.requireNonNull(
                requestItemRepository, "requestItemRepository must not be null");
        this.requestItemUnitRepository = Objects.requireNonNull(
                requestItemUnitRepository, "requestItemUnitRepository must not be null");
        this.equipmentModelRepository = Objects.requireNonNull(
                equipmentModelRepository, "equipmentModelRepository must not be null");
        this.equipmentUnitRepository = Objects.requireNonNull(
                equipmentUnitRepository, "equipmentUnitRepository must not be null");
        this.availabilityService = Objects.requireNonNull(
                availabilityService, "availabilityService must not be null");
        this.notificationDispatchService = Objects.requireNonNull(
                notificationDispatchService, "notificationDispatchService must not be null");
        this.requestStatusHistoryService = Objects.requireNonNull(
                requestStatusHistoryService, "requestStatusHistoryService must not be null");
        this.requestDetailAssembler = Objects.requireNonNull(
                requestDetailAssembler, "requestDetailAssembler must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional
    public RequestDetailDto approveRequest(
            Long requestId,
            ApproveRequestRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (requestId == null || requestId <= 0) {
            throw new BadRequestException("Request id must be a positive number");
        }

        RequestEntity request = requestRepository.findWithDetailsById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
        verifyReviewAccess(request, principal);

        if (request.getStatus() != RequestStatus.PENDING) {
            throw new ConflictException("Only PENDING requests can be approved");
        }

        List<RequestItemEntity> items = requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(requestId));
        if (items.isEmpty()) {
            throw new ConflictException("Request has no equipment items to approve");
        }

        List<Long> sortedModelIds = items.stream()
                .map(item -> item.getModel().getId())
                .distinct()
                .sorted()
                .toList();

        // Lock models in ascending ID order first, then lock the request row to serialize concurrent reviews.
        Map<Long, EquipmentModelEntity> lockedModelsById = equipmentModelRepository
                .lockAllByIdInOrderByIdAsc(sortedModelIds)
                .stream()
                .collect(Collectors.toMap(EquipmentModelEntity::getId, Function.identity()));
        requestRepository.lockById(requestId);

        RequestStatus persistedStatus = requestRepository.findStatusById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
        if (persistedStatus != RequestStatus.PENDING) {
            throw new ConflictException("Only PENDING requests can be approved");
        }

        Set<Long> occupiedUnitIds =
                availabilityService.findOccupiedUnitIds(request.getStartDate(), request.getEndDate());

        boolean hasManualAssignments = body != null
                && body.unitAssignments() != null
                && !body.unitAssignments().isEmpty();

        Map<RequestItemEntity, List<EquipmentUnitEntity>> selectedByItem = hasManualAssignments
                ? resolveManualAssignments(items, body.unitAssignments(), lockedModelsById, occupiedUnitIds)
                : resolveAutoAssignments(items, sortedModelIds, lockedModelsById, occupiedUnitIds);

        boolean containsPersonalAdmin = selectedByItem.values().stream()
                .flatMap(List::stream)
                .anyMatch(unit -> unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN);
        if (containsPersonalAdmin && !principal.hasRole(RoleCode.ADMIN)) {
            throw new ConflictException("Only ADMIN can approve requests with PERSONAL_ADMIN equipment");
        }

        List<RequestItemUnitEntity> itemUnitsToSave = new ArrayList<>();
        Set<Long> newlyAssignedUnitIds = new HashSet<>();
        for (Map.Entry<RequestItemEntity, List<EquipmentUnitEntity>> entry : selectedByItem.entrySet()) {
            for (EquipmentUnitEntity unit : entry.getValue()) {
                RequestItemUnitEntity link = new RequestItemUnitEntity();
                link.setRequestItem(entry.getKey());
                link.setUnit(unit);
                itemUnitsToSave.add(link);
                newlyAssignedUnitIds.add(unit.getId());
            }
        }
        requestItemUnitRepository.saveAllAndFlush(itemUnitsToSave);

        Instant now = clock.instant();
        request.setStatus(RequestStatus.APPROVED);
        request.setReviewedByUserId(principal.id());
        request.setReviewedAt(now);
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        requestStatusHistoryService.recordTransition(
                savedRequest, RequestStatus.PENDING, RequestStatus.APPROVED, principal.id(), null, now);

        autoRejectInsufficientCompetingPending(
                savedRequest,
                sortedModelIds,
                occupiedUnitIds,
                newlyAssignedUnitIds,
                now
        );

        notificationDispatchService.dispatchRequestApprovedNotification(savedRequest);
        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto rejectRequest(
            Long requestId,
            RejectRequestRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (requestId == null || requestId <= 0) {
            throw new BadRequestException("Request id must be a positive number");
        }
        if (body == null) {
            throw new BadRequestException("Request body must not be null");
        }
        String normalizedReason = TextNormalizer.requireNonBlankBounded(
                body.rejectionReason(), MAX_REJECTION_REASON_LENGTH, "Rejection reason");

        RequestEntity request = requestRepository.findWithDetailsById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
        verifyReviewAccess(request, principal);

        requestRepository.lockById(requestId);
        RequestStatus persistedStatus = requestRepository.findStatusById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
        if (persistedStatus != RequestStatus.PENDING) {
            throw new ConflictException("Only PENDING requests can be rejected");
        }

        Instant now = clock.instant();
        request.setStatus(RequestStatus.REJECTED);
        request.setRejectionReason(normalizedReason);
        request.setReviewedByUserId(principal.id());
        request.setReviewedAt(now);
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        requestStatusHistoryService.recordTransition(
                savedRequest, RequestStatus.PENDING, RequestStatus.REJECTED, principal.id(), normalizedReason, now);

        notificationDispatchService.dispatchRequestRejectedNotification(savedRequest, normalizedReason);
        return requestDetailAssembler.assemble(savedRequest);
    }

    /**
     * Enforces that only {@code ADMIN}, {@code CURATOR}, or an {@code EVENT_CURATOR}
     * assigned to the request's event can review it.
     */
    public void verifyReviewAccess(RequestEntity request, AuthenticatedUserPrincipal principal) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(principal, "principal must not be null");

        if (principal.hasRole(RoleCode.ADMIN) || principal.hasRole(RoleCode.CURATOR)) {
            return;
        }
        if (request.getEvent() != null && principal.hasEventCuratorAccess(request.getEvent().getId())) {
            return;
        }
        throw new ForbiddenException("You do not have permission to review this request");
    }

    private Map<RequestItemEntity, List<EquipmentUnitEntity>> resolveManualAssignments(
            List<RequestItemEntity> items,
            List<UnitAssignmentRequest> assignments,
            Map<Long, EquipmentModelEntity> lockedModelsById,
            Set<Long> occupiedUnitIds
    ) {
        Map<Long, RequestItemEntity> itemsById = items.stream()
                .collect(Collectors.toMap(RequestItemEntity::getId, Function.identity()));

        Set<Long> seenItemIds = new LinkedHashSet<>();
        Set<Long> allRequestedUnitIds = new LinkedHashSet<>();
        Map<Long, List<Long>> unitIdsByItemId = new LinkedHashMap<>();

        for (UnitAssignmentRequest assignment : assignments) {
            if (assignment == null || assignment.requestItemId() == null || assignment.requestItemId() <= 0) {
                throw new BadRequestException("Each unit assignment must specify a positive requestItemId");
            }
            if (!seenItemIds.add(assignment.requestItemId())) {
                throw new BadRequestException(
                        "Duplicate requestItemId in unitAssignments: " + assignment.requestItemId());
            }
            RequestItemEntity item = itemsById.get(assignment.requestItemId());
            if (item == null) {
                throw new BadRequestException(
                        "Request item " + assignment.requestItemId() + " does not belong to this request");
            }
            List<Long> unitIds = assignment.unitIds();
            if (unitIds == null || unitIds.isEmpty()) {
                throw new BadRequestException("unitIds must not be empty");
            }
            if (unitIds.size() != item.getQuantity()) {
                throw new BadRequestException(
                        "Expected " + item.getQuantity() + " unitIds for requestItem " + item.getId()
                                + ", got " + unitIds.size());
            }
            for (Long unitId : unitIds) {
                if (unitId == null || unitId <= 0) {
                    throw new BadRequestException("Each unitId must be a positive number");
                }
                if (!allRequestedUnitIds.add(unitId)) {
                    throw new BadRequestException("Duplicate unitId in unitAssignments: " + unitId);
                }
            }
            unitIdsByItemId.put(item.getId(), unitIds);
        }

        if (seenItemIds.size() != items.size()) {
            throw new BadRequestException("unitAssignments must cover all items of the request");
        }

        Map<Long, EquipmentUnitEntity> unitsById = equipmentUnitRepository
                .findWithDetailsByIdIn(allRequestedUnitIds)
                .stream()
                .collect(Collectors.toMap(EquipmentUnitEntity::getId, Function.identity()));

        for (Long unitId : allRequestedUnitIds) {
            if (!unitsById.containsKey(unitId)) {
                throw new ResourceNotFoundException("Equipment unit with id " + unitId + " was not found");
            }
        }

        Map<RequestItemEntity, List<EquipmentUnitEntity>> selectedByItem = new LinkedHashMap<>();
        for (RequestItemEntity item : items) {
            EquipmentModelEntity model = lockedModelsById.get(item.getModel().getId());
            List<Long> unitIds = unitIdsByItemId.get(item.getId());
            List<EquipmentUnitEntity> assignedUnits = new ArrayList<>(unitIds.size());

            for (Long unitId : unitIds) {
                EquipmentUnitEntity unit = unitsById.get(unitId);
                if (!unit.getModel().getId().equals(item.getModel().getId())) {
                    throw new BadRequestException(
                            "Equipment unit " + unitId + " does not belong to model " + item.getModel().getId());
                }
                if (model != null && model.isArchived()) {
                    throw new ConflictException("Equipment model '" + model.getName() + "' is archived");
                }
                if (model != null && model.isBookingBlocked()) {
                    throw new ConflictException("Equipment model '" + model.getName() + "' is blocked for booking");
                }
                if (unit.isArchived()) {
                    throw new ConflictException("Equipment unit " + unitId + " is archived");
                }
                if (!RequestDetailAssembler.isEligibleBookableUnit(unit)) {
                    throw new ConflictException(
                            "Equipment unit " + unitId + " is not eligible for booking");
                }
                if (occupiedUnitIds.contains(unitId)) {
                    throw new ConflictException(
                            "Equipment unit " + unitId + " is already reserved for this time interval");
                }
                assignedUnits.add(unit);
            }
            selectedByItem.put(item, assignedUnits);
        }
        return selectedByItem;
    }

    private Map<RequestItemEntity, List<EquipmentUnitEntity>> resolveAutoAssignments(
            List<RequestItemEntity> items,
            List<Long> sortedModelIds,
            Map<Long, EquipmentModelEntity> lockedModelsById,
            Set<Long> occupiedUnitIds
    ) {
        for (RequestItemEntity item : items) {
            EquipmentModelEntity model = lockedModelsById.get(item.getModel().getId());
            if (model != null && model.isArchived()) {
                throw new ConflictException("Equipment model '" + model.getName() + "' is archived");
            }
            if (model != null && model.isBookingBlocked()) {
                throw new ConflictException("Equipment model '" + model.getName() + "' is blocked for booking");
            }
        }

        Map<Long, List<EquipmentUnitEntity>> workingUnitsByModelId = equipmentUnitRepository
                .findWorkingUnblockedWithLocationByModelIds(sortedModelIds)
                .stream()
                .collect(Collectors.groupingBy(unit -> unit.getModel().getId()));

        Map<RequestItemEntity, List<EquipmentUnitEntity>> selectedByItem = new LinkedHashMap<>();
        for (RequestItemEntity item : items) {
            List<EquipmentUnitEntity> freeEligible = workingUnitsByModelId
                    .getOrDefault(item.getModel().getId(), List.of())
                    .stream()
                    .filter(RequestDetailAssembler::isEligibleBookableUnit)
                    .filter(unit -> !occupiedUnitIds.contains(unit.getId()))
                    .sorted(AUTO_SELECT_UNIT_ORDER)
                    .toList();

            if (freeEligible.size() < item.getQuantity()) {
                throw new ConflictException(
                        "Insufficient free units for model '" + item.getModel().getName() + "'");
            }
            selectedByItem.put(item, List.copyOf(freeEligible.subList(0, item.getQuantity())));
        }
        return selectedByItem;
    }

    private void autoRejectInsufficientCompetingPending(
            RequestEntity approvedRequest,
            List<Long> approvedModelIds,
            Set<Long> initialOccupiedUnitIds,
            Set<Long> newlyAssignedUnitIds,
            Instant now
    ) {
        List<RequestEntity> competingPending = requestRepository.findOverlappingPendingRequestsForModels(
                approvedRequest.getId(),
                approvedRequest.getStartDate(),
                approvedRequest.getEndDate(),
                approvedModelIds
        );
        if (competingPending.isEmpty()) {
            return;
        }

        List<Long> competingIds = competingPending.stream().map(RequestEntity::getId).toList();
        Map<Long, List<RequestItemEntity>> competingItemsByReqId = requestItemRepository
                .findByRequestIdInOrderByIdAsc(competingIds)
                .stream()
                .collect(Collectors.groupingBy(item -> item.getRequest().getId()));

        Set<Long> allCompetingModelIds = new LinkedHashSet<>();
        for (List<RequestItemEntity> otherItems : competingItemsByReqId.values()) {
            for (RequestItemEntity otherItem : otherItems) {
                allCompetingModelIds.add(otherItem.getModel().getId());
            }
        }
        if (allCompetingModelIds.isEmpty()) {
            return;
        }

        List<Long> sortedCompetingModelIds = allCompetingModelIds.stream().sorted().toList();
        Map<Long, List<EquipmentUnitEntity>> eligibleUnitsByModelId = equipmentUnitRepository
                .findWorkingUnblockedWithLocationByModelIds(sortedCompetingModelIds)
                .stream()
                .filter(RequestDetailAssembler::isEligibleBookableUnit)
                .collect(Collectors.groupingBy(unit -> unit.getModel().getId()));

        Map<TimeWindow, Set<Long>> occupiedCache = new HashMap<>();
        Set<Long> approvedWindowOccupied = new HashSet<>(initialOccupiedUnitIds);
        approvedWindowOccupied.addAll(newlyAssignedUnitIds);
        occupiedCache.put(
                new TimeWindow(approvedRequest.getStartDate(), approvedRequest.getEndDate()),
                approvedWindowOccupied
        );

        List<RequestEntity> toReject = new ArrayList<>();
        for (RequestEntity other : competingPending) {
            List<RequestItemEntity> otherItems = competingItemsByReqId.getOrDefault(other.getId(), List.of());
            if (otherItems.isEmpty()) {
                continue;
            }
            TimeWindow window = new TimeWindow(other.getStartDate(), other.getEndDate());
            Set<Long> occupiedForOther = occupiedCache.computeIfAbsent(window, w -> {
                Set<Long> occupied = new HashSet<>(availabilityService.findOccupiedUnitIds(w.start(), w.end()));
                // Ensure newly reserved units are always counted even in mocked unit tests.
                occupied.addAll(newlyAssignedUnitIds);
                return occupied;
            });

            if (hasInsufficientUnits(otherItems, eligibleUnitsByModelId, occupiedForOther)) {
                other.setStatus(RequestStatus.REJECTED);
                other.setRejectionReason(AUTO_REJECT_RESERVED_REASON);
                other.setReviewedByUserId(null);
                other.setReviewedAt(now);
                toReject.add(other);
            }
        }

        if (!toReject.isEmpty()) {
            requestRepository.saveAllAndFlush(toReject);
            for (RequestEntity rejected : toReject) {
                requestStatusHistoryService.recordTransition(
                        rejected,
                        RequestStatus.PENDING,
                        RequestStatus.REJECTED,
                        null,
                        AUTO_REJECT_RESERVED_REASON,
                        now
                );
                notificationDispatchService.dispatchRequestRejectedNotification(
                        rejected, AUTO_REJECT_RESERVED_REASON);
            }
        }
    }

    private static boolean hasInsufficientUnits(
            List<RequestItemEntity> items,
            Map<Long, List<EquipmentUnitEntity>> eligibleUnitsByModelId,
            Set<Long> occupiedUnitIds
    ) {
        for (RequestItemEntity item : items) {
            long freeCount = eligibleUnitsByModelId
                    .getOrDefault(item.getModel().getId(), List.of())
                    .stream()
                    .filter(unit -> !occupiedUnitIds.contains(unit.getId()))
                    .count();
            if (freeCount < item.getQuantity()) {
                return true;
            }
        }
        return false;
    }

    private record TimeWindow(Instant start, Instant end) {
    }
}
