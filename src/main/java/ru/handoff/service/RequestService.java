package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.CreateRequestItemRequest;
import ru.handoff.dto.CreateRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RequestStatusHistoryEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.exception.UnprocessableEntityException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.ModelAllowedTaskTypePair;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.TaskTypeRepository;
import ru.handoff.repository.UserRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service handling equipment booking request creation, business validation,
 * race-safe auto-approval for trusted users, and initial queue/notification dispatch.
 */
@Service
public class RequestService {

    private static final int MAX_PURPOSE_LENGTH = 2000;
    private static final int MAX_USAGE_LOCATION_LENGTH = 500;
    private static final int MAX_USAGE_BUILDING_LENGTH = 150;
    private static final long HOURS_PER_DAY = 24L;

    private static final Comparator<EquipmentUnitEntity> AUTO_ASSIGN_UNIT_ORDER = Comparator
            .comparingInt((EquipmentUnitEntity u) ->
                    u.getStorageLocation().getLocationType() == StorageLocationType.AUDITORIUM ? 0 : 1)
            .thenComparing(EquipmentUnitEntity::getId);

    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final TaskTypeRepository taskTypeRepository;
    private final EquipmentModelRepository equipmentModelRepository;
    private final EquipmentUnitRepository equipmentUnitRepository;
    private final BookingSettingRepository bookingSettingRepository;
    private final RequestRepository requestRepository;
    private final RequestItemRepository requestItemRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final EquipmentUnitAvailabilityService availabilityService;
    private final NotificationDispatchService notificationDispatchService;
    private final RequestStatusHistoryService requestStatusHistoryService;
    private final RequestDetailAssembler requestDetailAssembler;
    private final Clock clock;

    @Autowired
    public RequestService(
            UserRepository userRepository,
            EventRepository eventRepository,
            TaskTypeRepository taskTypeRepository,
            EquipmentModelRepository equipmentModelRepository,
            EquipmentUnitRepository equipmentUnitRepository,
            BookingSettingRepository bookingSettingRepository,
            RequestRepository requestRepository,
            RequestItemRepository requestItemRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            EquipmentUnitAvailabilityService availabilityService,
            NotificationDispatchService notificationDispatchService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler
    ) {
        this(
                userRepository,
                eventRepository,
                taskTypeRepository,
                equipmentModelRepository,
                equipmentUnitRepository,
                bookingSettingRepository,
                requestRepository,
                requestItemRepository,
                requestItemUnitRepository,
                availabilityService,
                notificationDispatchService,
                requestStatusHistoryService,
                requestDetailAssembler,
                Clock.systemUTC()
        );
    }

    RequestService(
            UserRepository userRepository,
            EventRepository eventRepository,
            TaskTypeRepository taskTypeRepository,
            EquipmentModelRepository equipmentModelRepository,
            EquipmentUnitRepository equipmentUnitRepository,
            BookingSettingRepository bookingSettingRepository,
            RequestRepository requestRepository,
            RequestItemRepository requestItemRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            EquipmentUnitAvailabilityService availabilityService,
            NotificationDispatchService notificationDispatchService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler,
            Clock clock
    ) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.eventRepository = Objects.requireNonNull(eventRepository, "eventRepository must not be null");
        this.taskTypeRepository = Objects.requireNonNull(taskTypeRepository, "taskTypeRepository must not be null");
        this.equipmentModelRepository = Objects.requireNonNull(
                equipmentModelRepository, "equipmentModelRepository must not be null");
        this.equipmentUnitRepository = Objects.requireNonNull(
                equipmentUnitRepository, "equipmentUnitRepository must not be null");
        this.bookingSettingRepository = Objects.requireNonNull(
                bookingSettingRepository, "bookingSettingRepository must not be null");
        this.requestRepository = Objects.requireNonNull(requestRepository, "requestRepository must not be null");
        this.requestItemRepository = Objects.requireNonNull(
                requestItemRepository, "requestItemRepository must not be null");
        this.requestItemUnitRepository = Objects.requireNonNull(
                requestItemUnitRepository, "requestItemUnitRepository must not be null");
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
    public RequestDetailDto createRequest(CreateRequestRequest request, Long currentUserId) {
        if (currentUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        UserEntity currentUser = loadActiveUserOrThrow(currentUserId);
        NormalizedRequestInput input = normalizeAndValidateInput(request);

        EventEntity event = resolveOptionalEvent(input.eventId());
        TaskTypeEntity taskType = resolveOptionalTaskType(input.taskTypeId());

        List<Long> sortedModelIds = input.items().stream()
                .map(NormalizedItem::modelId)
                .sorted()
                .toList();

        // Acquire deterministic ascending model row locks before reading occupancy/queue state to prevent races.
        Map<Long, EquipmentModelEntity> modelsById = lockAndVerifyModels(sortedModelIds);
        Map<Long, Set<Long>> allowedTaskTypesByModelId = loadAllowedTaskTypesByModelId(sortedModelIds);
        Map<Long, List<EquipmentUnitEntity>> workingUnitsByModelId = loadWorkingUnitsByModelId(sortedModelIds);
        EffectiveBookingLimitsResolver.BookingRuleSettings ruleSettings =
                EffectiveBookingLimitsResolver.loadBookingRuleSettings(bookingSettingRepository);

        Instant now = clock.instant();
        Map<Long, List<EquipmentUnitEntity>> eligibleUnitsByModelId = validateBusinessRules(
                input,
                modelsById,
                allowedTaskTypesByModelId,
                workingUnitsByModelId,
                ruleSettings,
                now
        );

        Set<Long> occupiedUnitIds = availabilityService.findOccupiedUnitIds(input.startDate(), input.endDate());
        Map<Long, List<EquipmentUnitEntity>> freeEligibleUnitsByModelId =
                filterFreeUnitsByModelId(eligibleUnitsByModelId, occupiedUnitIds);

        boolean hasOverlappingPending = currentUser.isTrusted()
                && requestItemRepository.existsOverlappingRequestForModels(
                        sortedModelIds,
                        List.of(RequestStatus.PENDING),
                        input.startDate(),
                        input.endDate()
                );

        Map<Long, List<EquipmentUnitEntity>> autoAssignedUnitsByModelId =
                trySelectAutoApprovalUnits(currentUser, hasOverlappingPending, input.items(), freeEligibleUnitsByModelId);
        boolean autoApproved = autoAssignedUnitsByModelId != null;

        boolean inQueue = !autoApproved && (hasOverlappingPending
                || requestItemRepository.existsOverlappingRequestForModels(
                        sortedModelIds,
                        RequestDetailAssembler.ACTIVE_QUEUE_STATUSES,
                        input.startDate(),
                        input.endDate()
                ));

        RequestEntity savedRequest = saveRequest(
                currentUser,
                event,
                taskType,
                input,
                autoApproved ? RequestStatus.APPROVED : RequestStatus.PENDING,
                now
        );
        RequestStatusHistoryEntity initialHistory = requestStatusHistoryService.recordTransition(
                savedRequest,
                null,
                savedRequest.getStatus(),
                currentUser.getId(),
                autoApproved ? "Auto-approved for trusted user" : null,
                now
        );
        List<RequestItemEntity> savedItems = saveRequestItems(savedRequest, input.items(), modelsById);

        Map<Long, List<EquipmentUnitEntity>> assignedUnitsByItemId = Map.of();
        boolean requiresOwnerApproval;

        if (autoApproved) {
            assignedUnitsByItemId = saveAssignedUnits(savedItems, autoAssignedUnitsByModelId);
            requiresOwnerApproval = hasPersonalAdminInAssignedUnits(assignedUnitsByItemId);
        } else {
            requiresOwnerApproval = hasPersonalAdminInFreeEligibleUnits(freeEligibleUnitsByModelId);
            notificationDispatchService.dispatchNewRequestNotifications(savedRequest);
        }

        return requestDetailAssembler.assembleCreated(
                savedRequest,
                savedItems,
                assignedUnitsByItemId,
                initialHistory == null ? List.of() : List.of(initialHistory),
                inQueue,
                requiresOwnerApproval
        );
    }

    private UserEntity loadActiveUserOrThrow(Long currentUserId) {
        UserEntity user = userRepository.findById(currentUserId)
                .orElseThrow(() -> new UnauthorizedException("Authentication is invalid for this account"));
        if (!user.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }
        return user;
    }

    private static NormalizedRequestInput normalizeAndValidateInput(CreateRequestRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body must not be null");
        }
        if (request.eventId() != null && request.eventId() <= 0) {
            throw new BadRequestException("eventId must be a positive number");
        }
        if (request.taskTypeId() != null && request.taskTypeId() <= 0) {
            throw new BadRequestException("taskTypeId must be a positive number");
        }

        String purpose = TextNormalizer.requireNonBlankBounded(
                request.purpose(), MAX_PURPOSE_LENGTH, "Purpose");
        String usageLocation = TextNormalizer.requireNonBlankBounded(
                request.usageLocation(), MAX_USAGE_LOCATION_LENGTH, "Usage location");
        String usageBuilding = TextNormalizer.normalizeOptionalBounded(
                request.usageBuilding(), MAX_USAGE_BUILDING_LENGTH, "Usage building");
        UsageLocationType usageLocationType = request.usageLocationType() != null
                ? request.usageLocationType()
                : UsageLocationType.OTHER;

        Instant startDate = DateTimeInputParser.parseRequiredStartDate(request.startDate(), "startDate");
        Instant endDate = DateTimeInputParser.parseRequiredEndDate(request.endDate(), "endDate");
        if (!endDate.isAfter(startDate)) {
            throw new BadRequestException("endDate must be after startDate");
        }

        List<NormalizedItem> items = normalizeAndValidateItems(request.items());
        return new NormalizedRequestInput(
                request.eventId(),
                request.taskTypeId(),
                purpose,
                usageLocation,
                usageBuilding,
                usageLocationType,
                startDate,
                endDate,
                items
        );
    }

    private static List<NormalizedItem> normalizeAndValidateItems(List<CreateRequestItemRequest> rawItems) {
        if (rawItems == null || rawItems.isEmpty()) {
            throw new BadRequestException("items must not be empty");
        }
        List<NormalizedItem> normalized = new ArrayList<>(rawItems.size());
        Set<Long> seenModelIds = new LinkedHashSet<>();
        for (CreateRequestItemRequest item : rawItems) {
            if (item == null) {
                throw new BadRequestException("items must not contain null entries");
            }
            if (item.modelId() == null || item.modelId() <= 0) {
                throw new BadRequestException("modelId must be a positive number");
            }
            if (item.quantity() == null || item.quantity() < 1) {
                throw new BadRequestException("quantity must be at least 1");
            }
            if (!seenModelIds.add(item.modelId())) {
                throw new BadRequestException("Duplicate modelId in items: " + item.modelId());
            }
            normalized.add(new NormalizedItem(item.modelId(), item.quantity()));
        }
        return normalized;
    }

    private EventEntity resolveOptionalEvent(Long eventId) {
        if (eventId == null) {
            return null;
        }
        EventEntity event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id " + eventId + " was not found"));
        if (event.isArchived()) {
            throw new ConflictException("Event with id " + eventId + " is archived and cannot be used for new requests");
        }
        return event;
    }

    private TaskTypeEntity resolveOptionalTaskType(Long taskTypeId) {
        if (taskTypeId == null) {
            return null;
        }
        return taskTypeRepository.findById(taskTypeId)
                .orElseThrow(() -> new ResourceNotFoundException("Task type with id " + taskTypeId + " was not found"));
    }

    private Map<Long, EquipmentModelEntity> lockAndVerifyModels(List<Long> sortedModelIds) {
        Map<Long, EquipmentModelEntity> modelsById = equipmentModelRepository
                .lockAllByIdInOrderByIdAsc(sortedModelIds)
                .stream()
                .collect(Collectors.toMap(EquipmentModelEntity::getId, Function.identity()));

        for (Long modelId : sortedModelIds) {
            if (!modelsById.containsKey(modelId)) {
                throw new ResourceNotFoundException("Equipment model with id " + modelId + " was not found");
            }
        }
        return modelsById;
    }

    private Map<Long, Set<Long>> loadAllowedTaskTypesByModelId(List<Long> sortedModelIds) {
        Map<Long, Set<Long>> map = new HashMap<>();
        for (ModelAllowedTaskTypePair pair : equipmentModelRepository.findAllowedTaskTypePairsByModelIds(sortedModelIds)) {
            map.computeIfAbsent(pair.modelId(), ignored -> new LinkedHashSet<>()).add(pair.taskTypeId());
        }
        return map;
    }

    private Map<Long, List<EquipmentUnitEntity>> loadWorkingUnitsByModelId(List<Long> sortedModelIds) {
        return equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(sortedModelIds).stream()
                .collect(Collectors.groupingBy(unit -> unit.getModel().getId()));
    }

    private static Map<Long, List<EquipmentUnitEntity>> validateBusinessRules(
            NormalizedRequestInput input,
            Map<Long, EquipmentModelEntity> modelsById,
            Map<Long, Set<Long>> allowedTaskTypesByModelId,
            Map<Long, List<EquipmentUnitEntity>> workingUnitsByModelId,
            EffectiveBookingLimitsResolver.BookingRuleSettings ruleSettings,
            Instant now
    ) {
        Duration requestedDuration = Duration.between(input.startDate(), input.endDate());
        Map<Long, List<EquipmentUnitEntity>> eligibleUnitsByModelId = new LinkedHashMap<>();
        long maxRequiredAdvanceHours = 0L;

        for (NormalizedItem item : input.items()) {
            EquipmentModelEntity model = modelsById.get(item.modelId());

            if (model.isArchived()) {
                throw new ConflictException(
                        "Equipment model '" + model.getName() + "' is archived and cannot be requested");
            }

            // Step 3: model not blocked & has enough working, unblocked, non-external units.
            if (model.isBookingBlocked()) {
                throw new UnprocessableEntityException(
                        "Equipment model '" + model.getName() + "' is blocked for booking");
            }
            List<EquipmentUnitEntity> eligibleUnits = workingUnitsByModelId
                    .getOrDefault(model.getId(), List.of())
                    .stream()
                    .filter(RequestDetailAssembler::isEligibleBookableUnit)
                    .toList();
            if (eligibleUnits.isEmpty()) {
                throw new UnprocessableEntityException(
                        "Equipment model '" + model.getName() + "' has no bookable non-external units");
            }
            if (item.quantity() > eligibleUnits.size()) {
                throw new UnprocessableEntityException(
                        "Requested quantity (" + item.quantity() + ") exceeds available non-external units ("
                                + eligibleUnits.size() + ") for model '" + model.getName() + "'");
            }
            eligibleUnitsByModelId.put(model.getId(), eligibleUnits);

            // Step 4: maximum booking duration per model.
            EffectiveBookingLimitsResolver.EffectiveLimits limits =
                    EffectiveBookingLimitsResolver.resolve(model, ruleSettings.defaultLimits());
            if (requestedDuration.compareTo(Duration.ofDays(limits.maxBookingDays())) > 0) {
                throw new UnprocessableEntityException(
                        "Booking duration exceeds maximum " + limits.maxBookingDays()
                                + " days for model '" + model.getName() + "'");
            }

            // Step 5: allowed task types restriction (empty set means unrestricted).
            Set<Long> allowedTaskTypeIds = allowedTaskTypesByModelId.getOrDefault(model.getId(), Set.of());
            if (!allowedTaskTypeIds.isEmpty()
                    && (input.taskTypeId() == null || !allowedTaskTypeIds.contains(input.taskTypeId()))) {
                throw new UnprocessableEntityException(
                        "Task type is not allowed for model '" + model.getName() + "'");
            }

            // Step 6 (part 1): compute applicable minimum advance hours for this item.
            long itemAdvanceHours = limits.minAdvanceHours();

            long nonAdminHomeEligibleCount = eligibleUnits.stream()
                    .filter(unit -> unit.getStorageLocation().getLocationType() != StorageLocationType.ADMIN_HOME
                            && unit.getOwnerInfo() != OwnerInfo.PERSONAL_ADMIN)
                    .count();
            if (nonAdminHomeEligibleCount < item.quantity()) {
                itemAdvanceHours = Math.max(itemAdvanceHours, ruleSettings.adminHomeMinAdvanceHours());
            }

            boolean requiresUniversityPassOrUniversityOwned = eligibleUnits.stream()
                    .anyMatch(unit -> unit.isRequiresUniversityPass()
                            || unit.getOwnerInfo() == OwnerInfo.UNIVERSITY);
            if (input.usageLocationType() != UsageLocationType.UNIVERSITY_BUILDING
                    && requiresUniversityPassOrUniversityOwned) {
                long passAdvanceHours = (long) ruleSettings.universityPassMaxDays() * HOURS_PER_DAY;
                itemAdvanceHours = Math.max(itemAdvanceHours, passAdvanceHours);
            }

            maxRequiredAdvanceHours = Math.max(maxRequiredAdvanceHours, itemAdvanceHours);
        }

        // Step 6 (part 2): check startDate against maximum advance lead time across the entire kit.
        Instant minAllowedStart = now.plus(Duration.ofHours(maxRequiredAdvanceHours));
        if (input.startDate().isBefore(minAllowedStart)) {
            throw new UnprocessableEntityException(
                    "Booking startDate must be at least " + maxRequiredAdvanceHours + " hours in advance");
        }

        return eligibleUnitsByModelId;
    }

    private static Map<Long, List<EquipmentUnitEntity>> filterFreeUnitsByModelId(
            Map<Long, List<EquipmentUnitEntity>> eligibleUnitsByModelId,
            Set<Long> occupiedUnitIds
    ) {
        Map<Long, List<EquipmentUnitEntity>> freeByModelId = new LinkedHashMap<>();
        for (Map.Entry<Long, List<EquipmentUnitEntity>> entry : eligibleUnitsByModelId.entrySet()) {
            List<EquipmentUnitEntity> freeUnits = entry.getValue().stream()
                    .filter(unit -> !occupiedUnitIds.contains(unit.getId()))
                    .toList();
            freeByModelId.put(entry.getKey(), freeUnits);
        }
        return freeByModelId;
    }

    private static Map<Long, List<EquipmentUnitEntity>> trySelectAutoApprovalUnits(
            UserEntity currentUser,
            boolean hasOverlappingPending,
            List<NormalizedItem> items,
            Map<Long, List<EquipmentUnitEntity>> freeEligibleUnitsByModelId
    ) {
        if (!currentUser.isTrusted() || hasOverlappingPending) {
            return null;
        }
        Map<Long, List<EquipmentUnitEntity>> selectedByModelId = new LinkedHashMap<>();
        for (NormalizedItem item : items) {
            List<EquipmentUnitEntity> candidates = freeEligibleUnitsByModelId
                    .getOrDefault(item.modelId(), List.of())
                    .stream()
                    .filter(unit -> unit.getOwnerInfo() != OwnerInfo.PERSONAL_ADMIN)
                    .sorted(AUTO_ASSIGN_UNIT_ORDER)
                    .toList();
            if (candidates.size() < item.quantity()) {
                return null;
            }
            selectedByModelId.put(item.modelId(), List.copyOf(candidates.subList(0, item.quantity())));
        }
        return selectedByModelId;
    }

    private RequestEntity saveRequest(
            UserEntity currentUser,
            EventEntity event,
            TaskTypeEntity taskType,
            NormalizedRequestInput input,
            RequestStatus status,
            Instant now
    ) {
        RequestEntity entity = new RequestEntity();
        entity.setUser(currentUser);
        entity.setEvent(event);
        entity.setTaskType(taskType);
        entity.setPurpose(input.purpose());
        entity.setUsageLocation(input.usageLocation());
        entity.setUsageBuilding(input.usageBuilding());
        entity.setUsageLocationType(input.usageLocationType());
        entity.setStartDate(input.startDate());
        entity.setEndDate(input.endDate());
        entity.setStatus(status);
        entity.setHasPendingExtension(false);
        entity.setReviewedByUserId(null);
        entity.setReviewedAt(null);
        entity.setCreatedAt(now);
        return requestRepository.saveAndFlush(entity);
    }

    private List<RequestItemEntity> saveRequestItems(
            RequestEntity savedRequest,
            List<NormalizedItem> items,
            Map<Long, EquipmentModelEntity> modelsById
    ) {
        List<RequestItemEntity> entities = new ArrayList<>(items.size());
        for (NormalizedItem item : items) {
            RequestItemEntity itemEntity = new RequestItemEntity();
            itemEntity.setRequest(savedRequest);
            itemEntity.setModel(modelsById.get(item.modelId()));
            itemEntity.setQuantity(item.quantity());
            entities.add(itemEntity);
        }
        return requestItemRepository.saveAllAndFlush(entities);
    }

    private Map<Long, List<EquipmentUnitEntity>> saveAssignedUnits(
            List<RequestItemEntity> savedItems,
            Map<Long, List<EquipmentUnitEntity>> selectedUnitsByModelId
    ) {
        List<RequestItemUnitEntity> toSave = new ArrayList<>();
        Map<Long, List<EquipmentUnitEntity>> assignedByItemId = new LinkedHashMap<>();

        for (RequestItemEntity savedItem : savedItems) {
            List<EquipmentUnitEntity> units = selectedUnitsByModelId.getOrDefault(
                    savedItem.getModel().getId(), List.of());
            assignedByItemId.put(savedItem.getId(), units);
            for (EquipmentUnitEntity unit : units) {
                RequestItemUnitEntity link = new RequestItemUnitEntity();
                link.setRequestItem(savedItem);
                link.setUnit(unit);
                toSave.add(link);
            }
        }
        if (!toSave.isEmpty()) {
            requestItemUnitRepository.saveAllAndFlush(toSave);
        }
        return assignedByItemId;
    }

    private static boolean hasPersonalAdminInAssignedUnits(Map<Long, List<EquipmentUnitEntity>> assignedUnitsByItemId) {
        return assignedUnitsByItemId.values().stream()
                .flatMap(List::stream)
                .anyMatch(unit -> unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN);
    }

    private static boolean hasPersonalAdminInFreeEligibleUnits(
            Map<Long, List<EquipmentUnitEntity>> freeEligibleUnitsByModelId
    ) {
        return freeEligibleUnitsByModelId.values().stream()
                .flatMap(List::stream)
                .anyMatch(unit -> unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN);
    }

    private record NormalizedRequestInput(
            Long eventId,
            Long taskTypeId,
            String purpose,
            String usageLocation,
            String usageBuilding,
            UsageLocationType usageLocationType,
            Instant startDate,
            Instant endDate,
            List<NormalizedItem> items
    ) {
    }

    private record NormalizedItem(Long modelId, int quantity) {
    }
}
