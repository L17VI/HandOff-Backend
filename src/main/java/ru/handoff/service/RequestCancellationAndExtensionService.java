package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.CreateExtensionRequest;
import ru.handoff.dto.RejectRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.exception.UnprocessableEntityException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Service handling request cancellation ({@code PENDING/APPROVED -> CANCELLED})
 * and booking extension lifecycle (creation with trusted auto-approval, staff approval, and staff rejection).
 */
@Service
public class RequestCancellationAndExtensionService {

    private static final int MAX_EXTENSION_REASON_LENGTH = 2000;
    private static final int MAX_REJECTION_REASON_LENGTH = 2000;

    private final RequestRepository requestRepository;
    private final RequestItemRepository requestItemRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final RequestExtensionRepository requestExtensionRepository;
    private final EquipmentModelRepository equipmentModelRepository;
    private final BookingSettingRepository bookingSettingRepository;
    private final UserRepository userRepository;
    private final EquipmentUnitAvailabilityService availabilityService;
    private final NotificationDispatchService notificationDispatchService;
    private final RequestReviewService requestReviewService;
    private final RequestStatusHistoryService requestStatusHistoryService;
    private final RequestDetailAssembler requestDetailAssembler;
    private final Clock clock;

    @Autowired
    public RequestCancellationAndExtensionService(
            RequestRepository requestRepository,
            RequestItemRepository requestItemRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            RequestExtensionRepository requestExtensionRepository,
            EquipmentModelRepository equipmentModelRepository,
            BookingSettingRepository bookingSettingRepository,
            UserRepository userRepository,
            EquipmentUnitAvailabilityService availabilityService,
            NotificationDispatchService notificationDispatchService,
            RequestReviewService requestReviewService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler
    ) {
        this(
                requestRepository,
                requestItemRepository,
                requestItemUnitRepository,
                requestExtensionRepository,
                equipmentModelRepository,
                bookingSettingRepository,
                userRepository,
                availabilityService,
                notificationDispatchService,
                requestReviewService,
                requestStatusHistoryService,
                requestDetailAssembler,
                Clock.systemUTC()
        );
    }

    RequestCancellationAndExtensionService(
            RequestRepository requestRepository,
            RequestItemRepository requestItemRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            RequestExtensionRepository requestExtensionRepository,
            EquipmentModelRepository equipmentModelRepository,
            BookingSettingRepository bookingSettingRepository,
            UserRepository userRepository,
            EquipmentUnitAvailabilityService availabilityService,
            NotificationDispatchService notificationDispatchService,
            RequestReviewService requestReviewService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler,
            Clock clock
    ) {
        this.requestRepository = Objects.requireNonNull(requestRepository, "requestRepository must not be null");
        this.requestItemRepository = Objects.requireNonNull(
                requestItemRepository, "requestItemRepository must not be null");
        this.requestItemUnitRepository = Objects.requireNonNull(
                requestItemUnitRepository, "requestItemUnitRepository must not be null");
        this.requestExtensionRepository = Objects.requireNonNull(
                requestExtensionRepository, "requestExtensionRepository must not be null");
        this.equipmentModelRepository = Objects.requireNonNull(
                equipmentModelRepository, "equipmentModelRepository must not be null");
        this.bookingSettingRepository = Objects.requireNonNull(
                bookingSettingRepository, "bookingSettingRepository must not be null");
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.availabilityService = Objects.requireNonNull(
                availabilityService, "availabilityService must not be null");
        this.notificationDispatchService = Objects.requireNonNull(
                notificationDispatchService, "notificationDispatchService must not be null");
        this.requestReviewService = Objects.requireNonNull(
                requestReviewService, "requestReviewService must not be null");
        this.requestStatusHistoryService = Objects.requireNonNull(
                requestStatusHistoryService, "requestStatusHistoryService must not be null");
        this.requestDetailAssembler = Objects.requireNonNull(
                requestDetailAssembler, "requestDetailAssembler must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional
    public RequestDetailDto cancelRequest(Long requestId, AuthenticatedUserPrincipal principal) {
        requireAuthenticated(principal);
        validatePositiveId(requestId, "Request id");

        RequestEntity request = loadRequestOrThrow(requestId);
        verifyCancelAccess(request, principal);

        requestRepository.lockById(requestId);
        RequestStatus persistedStatus = findPersistedRequestStatusOrThrow(requestId);
        if (persistedStatus != RequestStatus.PENDING && persistedStatus != RequestStatus.APPROVED) {
            throw new ConflictException("Only PENDING or APPROVED requests can be cancelled");
        }

        if (persistedStatus == RequestStatus.APPROVED) {
            requestItemUnitRepository.deleteByRequestId(requestId);
        }

        request.setStatus(RequestStatus.CANCELLED);
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        requestStatusHistoryService.recordTransition(
                savedRequest, persistedStatus, RequestStatus.CANCELLED, principal.id(), null, clock.instant());
        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto createExtension(
            Long requestId,
            CreateExtensionRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        requireAuthenticated(principal);
        validatePositiveId(requestId, "Request id");
        if (body == null) {
            throw new BadRequestException("Request body must not be null");
        }

        UserEntity currentUser = userRepository.findById(principal.id())
                .orElseThrow(() -> new UnauthorizedException("Authentication is invalid for this account"));
        if (!currentUser.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }

        RequestEntity request = loadRequestOrThrow(requestId);
        if (!principal.id().equals(request.getUser().getId())) {
            throw new ForbiddenException("Only the request initiator can request an extension");
        }

        if (!EffectiveBookingLimitsResolver.isAllowStudentExtensions(bookingSettingRepository)) {
            throw new ConflictException("Booking extensions are currently disabled by system settings");
        }

        Instant newEndDate = DateTimeInputParser.parseRequiredEndDate(body.newEndDate(), "newEndDate");
        String normalizedReason = TextNormalizer.requireNonBlankBounded(
                body.reason(), MAX_EXTENSION_REASON_LENGTH, "Reason");

        List<RequestItemEntity> items = requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(requestId));
        if (items.isEmpty()) {
            throw new ConflictException("Request has no equipment items");
        }
        List<Long> sortedModelIds = items.stream()
                .map(item -> item.getModel().getId())
                .distinct()
                .sorted()
                .toList();

        // Lock models in ascending ID order first, then lock the request row to serialize concurrent operations.
        List<EquipmentModelEntity> lockedModels = equipmentModelRepository.lockAllByIdInOrderByIdAsc(sortedModelIds);
        requestRepository.lockById(requestId);

        RequestStatus persistedStatus = findPersistedRequestStatusOrThrow(requestId);
        if (persistedStatus != RequestStatus.ISSUED && persistedStatus != RequestStatus.OVERDUE) {
            throw new ConflictException("Only ISSUED or OVERDUE requests can be extended");
        }
        boolean persistedHasPendingExtension = requestRepository.findHasPendingExtensionById(requestId)
                .orElse(request.isHasPendingExtension());
        if (persistedHasPendingExtension || request.isHasPendingExtension()) {
            throw new ConflictException("Request already has a pending extension");
        }

        Instant now = clock.instant();
        Instant oldEndDate = request.getEndDate();
        if (!newEndDate.isAfter(oldEndDate) || !newEndDate.isAfter(now)) {
            throw new BadRequestException("newEndDate must be after both current endDate and current time");
        }

        EffectiveBookingLimitsResolver.DefaultBookingLimits defaultLimits =
                EffectiveBookingLimitsResolver.loadDefaultLimits(bookingSettingRepository, lockedModels);
        Duration totalBookingDuration = Duration.between(request.getStartDate(), newEndDate);
        for (EquipmentModelEntity model : lockedModels) {
            EffectiveBookingLimitsResolver.EffectiveLimits limits =
                    EffectiveBookingLimitsResolver.resolve(model, defaultLimits);
            if (totalBookingDuration.compareTo(Duration.ofDays(limits.maxBookingDays())) > 0) {
                throw new UnprocessableEntityException(
                        "Requested extension exceeds maximum booking duration of "
                                + limits.maxBookingDays() + " days for model '" + model.getName() + "'");
            }
        }

        boolean autoApprove = canAutoApproveTrustedExtension(
                currentUser, requestId, sortedModelIds, oldEndDate, newEndDate);

        RequestExtensionEntity extension = new RequestExtensionEntity();
        extension.setRequest(request);
        extension.setRequestedByUser(currentUser);
        extension.setOldEndDate(oldEndDate);
        extension.setNewEndDate(newEndDate);
        extension.setReason(normalizedReason);
        extension.setCreatedAt(now);

        if (autoApprove) {
            extension.setStatus(RequestExtensionStatus.APPROVED);
            extension.setReviewedByUserId(null);
            extension.setReviewedAt(now);
            requestExtensionRepository.saveAndFlush(extension);

            request.setEndDate(newEndDate);
            request.setHasPendingExtension(false);
            if (persistedStatus == RequestStatus.OVERDUE) {
                request.setStatus(RequestStatus.ISSUED);
            }
        } else {
            extension.setStatus(RequestExtensionStatus.PENDING);
            requestExtensionRepository.saveAndFlush(extension);

            request.setHasPendingExtension(true);
        }

        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        if (autoApprove && persistedStatus == RequestStatus.OVERDUE) {
            requestStatusHistoryService.recordTransition(
                    savedRequest,
                    RequestStatus.OVERDUE,
                    RequestStatus.ISSUED,
                    principal.id(),
                    "Auto-approved extension",
                    now
            );
        }
        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto approveExtension(
            Long requestId,
            Long extensionId,
            AuthenticatedUserPrincipal principal
    ) {
        requireAuthenticated(principal);
        validatePositiveId(requestId, "Request id");
        validatePositiveId(extensionId, "Extension id");

        RequestEntity request = loadRequestOrThrow(requestId);
        requestReviewService.verifyReviewAccess(request, principal);

        RequestExtensionEntity extension = findExtensionForRequestOrThrow(extensionId, requestId);

        List<RequestItemEntity> items = requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(requestId));
        List<Long> sortedModelIds = items.stream()
                .map(item -> item.getModel().getId())
                .distinct()
                .sorted()
                .toList();
        if (!sortedModelIds.isEmpty()) {
            equipmentModelRepository.lockAllByIdInOrderByIdAsc(sortedModelIds);
        }
        requestRepository.lockById(requestId);

        RequestExtensionStatus persistedExtensionStatus = findPersistedExtensionStatusOrThrow(extensionId);
        if (persistedExtensionStatus != RequestExtensionStatus.PENDING) {
            throw new ConflictException("Only PENDING extensions can be approved");
        }
        RequestStatus persistedRequestStatus = findPersistedRequestStatusOrThrow(requestId);
        if (persistedRequestStatus != RequestStatus.ISSUED && persistedRequestStatus != RequestStatus.OVERDUE) {
            throw new ConflictException("Extensions can only be approved for ISSUED or OVERDUE requests");
        }

        List<EquipmentUnitEntity> assignedUnits = requestItemUnitRepository.findAssignedUnitsByRequestId(requestId);
        boolean containsPersonalAdmin = assignedUnits.stream()
                .anyMatch(unit -> unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN);
        if (containsPersonalAdmin && !principal.hasRole(RoleCode.ADMIN)) {
            throw new ConflictException("Only ADMIN can approve extensions with PERSONAL_ADMIN equipment");
        }

        Set<Long> occupiedUnitIds = availabilityService.findOccupiedUnitIdsExcludingRequest(
                extension.getOldEndDate(), extension.getNewEndDate(), requestId);
        boolean anyUnitOccupied = assignedUnits.stream()
                .anyMatch(unit -> occupiedUnitIds.contains(unit.getId()));
        if (anyUnitOccupied) {
            throw new ConflictException("Assigned equipment units are already reserved for the extended interval");
        }

        Instant now = clock.instant();
        extension.setStatus(RequestExtensionStatus.APPROVED);
        extension.setReviewedByUserId(principal.id());
        extension.setReviewedAt(now);
        requestExtensionRepository.saveAndFlush(extension);

        request.setEndDate(extension.getNewEndDate());
        request.setHasPendingExtension(false);
        if (persistedRequestStatus == RequestStatus.OVERDUE) {
            request.setStatus(RequestStatus.ISSUED);
        }
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        if (persistedRequestStatus == RequestStatus.OVERDUE) {
            requestStatusHistoryService.recordTransition(
                    savedRequest,
                    RequestStatus.OVERDUE,
                    RequestStatus.ISSUED,
                    principal.id(),
                    "Extension approved",
                    now
            );
        }

        notificationDispatchService.dispatchExtensionDecisionNotification(savedRequest, extension);
        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto rejectExtension(
            Long requestId,
            Long extensionId,
            RejectRequestRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        requireAuthenticated(principal);
        validatePositiveId(requestId, "Request id");
        validatePositiveId(extensionId, "Extension id");
        if (body == null) {
            throw new BadRequestException("Request body must not be null");
        }
        String normalizedReason = TextNormalizer.requireNonBlankBounded(
                body.rejectionReason(), MAX_REJECTION_REASON_LENGTH, "Rejection reason");

        RequestEntity request = loadRequestOrThrow(requestId);
        requestReviewService.verifyReviewAccess(request, principal);

        RequestExtensionEntity extension = findExtensionForRequestOrThrow(extensionId, requestId);

        requestRepository.lockById(requestId);
        RequestExtensionStatus persistedExtensionStatus = findPersistedExtensionStatusOrThrow(extensionId);
        if (persistedExtensionStatus != RequestExtensionStatus.PENDING) {
            throw new ConflictException("Only PENDING extensions can be rejected");
        }

        Instant now = clock.instant();
        extension.setStatus(RequestExtensionStatus.REJECTED);
        extension.setRejectionReason(normalizedReason);
        extension.setReviewedByUserId(principal.id());
        extension.setReviewedAt(now);
        requestExtensionRepository.saveAndFlush(extension);

        request.setHasPendingExtension(false);
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);

        notificationDispatchService.dispatchExtensionDecisionNotification(savedRequest, extension);
        return requestDetailAssembler.assemble(savedRequest);
    }

    private boolean canAutoApproveTrustedExtension(
            UserEntity currentUser,
            Long requestId,
            List<Long> sortedModelIds,
            Instant oldEndDate,
            Instant newEndDate
    ) {
        if (!currentUser.isTrusted()) {
            return false;
        }
        List<EquipmentUnitEntity> assignedUnits = requestItemUnitRepository.findAssignedUnitsByRequestId(requestId);
        boolean hasPersonalAdmin = assignedUnits.stream()
                .anyMatch(unit -> unit.getOwnerInfo() == OwnerInfo.PERSONAL_ADMIN);
        if (hasPersonalAdmin) {
            return false;
        }

        Set<Long> occupiedUnitIds = availabilityService.findOccupiedUnitIdsExcludingRequest(
                oldEndDate, newEndDate, requestId);
        boolean anyUnitOccupied = assignedUnits.stream()
                .anyMatch(unit -> occupiedUnitIds.contains(unit.getId()));
        if (anyUnitOccupied) {
            return false;
        }

        return !requestItemRepository.existsOverlappingRequestForModelsExcluding(
                sortedModelIds,
                List.of(RequestStatus.PENDING),
                oldEndDate,
                newEndDate,
                requestId
        );
    }

    private static void verifyCancelAccess(RequestEntity request, AuthenticatedUserPrincipal principal) {
        if (principal.id().equals(request.getUser().getId())
                || principal.hasRole(RoleCode.ADMIN)
                || principal.hasRole(RoleCode.CURATOR)) {
            return;
        }
        if (request.getEvent() != null && principal.hasEventCuratorAccess(request.getEvent().getId())) {
            return;
        }
        throw new ForbiddenException("You do not have permission to cancel this request");
    }

    private RequestEntity loadRequestOrThrow(Long requestId) {
        return requestRepository.findWithDetailsById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
    }

    private RequestExtensionEntity findExtensionForRequestOrThrow(Long extensionId, Long requestId) {
        return requestExtensionRepository.findByIdAndRequestId(extensionId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Extension with id " + extensionId + " was not found for request " + requestId));
    }

    private RequestStatus findPersistedRequestStatusOrThrow(Long requestId) {
        return requestRepository.findStatusById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
    }

    private RequestExtensionStatus findPersistedExtensionStatusOrThrow(Long extensionId) {
        return requestExtensionRepository.findStatusById(extensionId)
                .orElseThrow(() -> new ResourceNotFoundException("Extension with id " + extensionId + " was not found"));
    }

    private static void requireAuthenticated(AuthenticatedUserPrincipal principal) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
    }

    private static void validatePositiveId(Long id, String fieldName) {
        if (id == null || id <= 0) {
            throw new BadRequestException(fieldName + " must be a positive number");
        }
    }
}
