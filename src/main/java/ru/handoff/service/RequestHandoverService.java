package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.ResolveReturnIssueRequest;
import ru.handoff.dto.ReturnIssueInputRequest;
import ru.handoff.dto.ReturnRequestRequest;
import ru.handoff.dto.VerifyReturnRequest;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.ReturnIssueRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service handling physical equipment handover lifecycle:
 * pickup ({@code APPROVED -> ISSUED}), return ({@code ISSUED/OVERDUE -> RETURNED/DISPUTE}),
 * staff return verification ({@code RETURNED -> verified RETURNED/DISPUTE}),
 * and admin return-issue resolution.
 */
@Service
public class RequestHandoverService {

    private static final int MAX_DESCRIPTION_LENGTH = 2000;
    private static final int MAX_RESOLUTION_NOTES_LENGTH = 2000;
    private static final int MAX_PHOTO_URLS_PER_ISSUE = 10;

    private final RequestRepository requestRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final ReturnIssueRepository returnIssueRepository;
    private final UserRepository userRepository;
    private final RequestReviewService requestReviewService;
    private final RequestStatusHistoryService requestStatusHistoryService;
    private final RequestDetailAssembler requestDetailAssembler;
    private final Clock clock;

    @Autowired
    public RequestHandoverService(
            RequestRepository requestRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            ReturnIssueRepository returnIssueRepository,
            UserRepository userRepository,
            RequestReviewService requestReviewService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler
    ) {
        this(
                requestRepository,
                requestItemUnitRepository,
                returnIssueRepository,
                userRepository,
                requestReviewService,
                requestStatusHistoryService,
                requestDetailAssembler,
                Clock.systemUTC()
        );
    }

    RequestHandoverService(
            RequestRepository requestRepository,
            RequestItemUnitRepository requestItemUnitRepository,
            ReturnIssueRepository returnIssueRepository,
            UserRepository userRepository,
            RequestReviewService requestReviewService,
            RequestStatusHistoryService requestStatusHistoryService,
            RequestDetailAssembler requestDetailAssembler,
            Clock clock
    ) {
        this.requestRepository = Objects.requireNonNull(requestRepository, "requestRepository must not be null");
        this.requestItemUnitRepository = Objects.requireNonNull(
                requestItemUnitRepository, "requestItemUnitRepository must not be null");
        this.returnIssueRepository = Objects.requireNonNull(
                returnIssueRepository, "returnIssueRepository must not be null");
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.requestReviewService = Objects.requireNonNull(
                requestReviewService, "requestReviewService must not be null");
        this.requestStatusHistoryService = Objects.requireNonNull(
                requestStatusHistoryService, "requestStatusHistoryService must not be null");
        this.requestDetailAssembler = Objects.requireNonNull(
                requestDetailAssembler, "requestDetailAssembler must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional
    public RequestDetailDto pickupRequest(Long requestId, AuthenticatedUserPrincipal principal) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        validatePositiveId(requestId, "Request id");

        RequestEntity request = loadRequestOrThrow(requestId);
        verifyPickupAccess(request, principal);

        requestRepository.lockById(requestId);
        RequestStatus persistedStatus = findPersistedStatusOrThrow(requestId);
        if (persistedStatus != RequestStatus.APPROVED) {
            throw new ConflictException("Only APPROVED requests can be picked up");
        }

        Instant now = clock.instant();
        LocalDate todayUtc = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate startDateUtc = LocalDate.ofInstant(request.getStartDate(), ZoneOffset.UTC);
        if (todayUtc.isBefore(startDateUtc)) {
            throw new ConflictException("Request cannot be picked up before its start date");
        }

        request.setStatus(RequestStatus.ISSUED);
        request.setActualIssuedAt(now);
        request.setIssuedByUserId(principal.id());
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        requestStatusHistoryService.recordTransition(
                savedRequest, RequestStatus.APPROVED, RequestStatus.ISSUED, principal.id(), null, now);

        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto returnRequest(
            Long requestId,
            ReturnRequestRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        validatePositiveId(requestId, "Request id");
        if (body == null || body.hasIssues() == null) {
            throw new BadRequestException("hasIssues is required");
        }

        RequestEntity request = loadRequestOrThrow(requestId);
        if (!principal.id().equals(request.getUser().getId())) {
            throw new ForbiddenException("Only the request initiator can return equipment");
        }

        requestRepository.lockById(requestId);
        RequestStatus persistedStatus = findPersistedStatusOrThrow(requestId);
        if (persistedStatus != RequestStatus.ISSUED && persistedStatus != RequestStatus.OVERDUE) {
            throw new ConflictException("Only ISSUED or OVERDUE requests can be returned");
        }

        Instant now = clock.instant();
        Instant returnTime = (request.getActualIssuedAt() != null && now.isBefore(request.getActualIssuedAt()))
                ? request.getActualIssuedAt()
                : now;

        if (!body.hasIssues()) {
            if (body.issues() != null && !body.issues().isEmpty()) {
                throw new BadRequestException("Issues must be empty when hasIssues is false");
            }
            request.setStatus(RequestStatus.RETURNED);
        } else {
            List<ReturnIssueEntity> issues =
                    validateAndBuildIssues(request, body.issues(), request.getUser(), now);
            returnIssueRepository.saveAllAndFlush(issues);
            request.setStatus(RequestStatus.DISPUTE);
        }

        request.setReceivedByUserId(null);
        request.setActualReturnedAt(returnTime);
        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        requestStatusHistoryService.recordTransition(
                savedRequest, persistedStatus, savedRequest.getStatus(), principal.id(), null, returnTime);

        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto verifyReturn(
            Long requestId,
            VerifyReturnRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        validatePositiveId(requestId, "Request id");
        if (body == null || body.isComplete() == null) {
            throw new BadRequestException("isComplete is required");
        }

        RequestEntity request = loadRequestOrThrow(requestId);
        requestReviewService.verifyReviewAccess(request, principal);

        requestRepository.lockById(requestId);
        RequestStatus persistedStatus = findPersistedStatusOrThrow(requestId);
        if (persistedStatus != RequestStatus.RETURNED) {
            throw new ConflictException("Only RETURNED requests can be verified");
        }

        boolean alreadyReceived = request.getReceivedByUserId() != null
                || Boolean.TRUE.equals(requestRepository.isReturnReceivedById(requestId).orElse(false));
        if (alreadyReceived) {
            throw new ConflictException("Request return has already been verified");
        }

        Instant disputeAt = null;
        if (body.isComplete()) {
            if (body.issues() != null && !body.issues().isEmpty()) {
                throw new BadRequestException("Issues must be empty when isComplete is true");
            }
            request.setReceivedByUserId(principal.id());
        } else {
            if (body.issues() == null || body.issues().isEmpty()) {
                throw new BadRequestException("At least one return issue must be provided");
            }
            UserEntity reporter = userRepository.findById(principal.id())
                    .orElseThrow(() -> new UnauthorizedException("Authenticated user was not found"));
            disputeAt = clock.instant();
            List<ReturnIssueEntity> issues = validateAndBuildIssues(request, body.issues(), reporter, disputeAt);
            returnIssueRepository.saveAllAndFlush(issues);
            request.setReceivedByUserId(principal.id());
            request.setStatus(RequestStatus.DISPUTE);
        }

        RequestEntity savedRequest = requestRepository.saveAndFlush(request);
        if (disputeAt != null) {
            requestStatusHistoryService.recordTransition(
                    savedRequest, RequestStatus.RETURNED, RequestStatus.DISPUTE, principal.id(), null, disputeAt);
        }
        return requestDetailAssembler.assemble(savedRequest);
    }

    @Transactional
    public RequestDetailDto resolveReturnIssue(
            Long requestId,
            Long issueId,
            ResolveReturnIssueRequest body,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (!principal.hasRole(RoleCode.ADMIN)) {
            throw new ForbiddenException("Only ADMIN can resolve return issues");
        }
        validatePositiveId(requestId, "Request id");
        validatePositiveId(issueId, "Issue id");
        if (body == null || body.isResolved() == null) {
            throw new BadRequestException("isResolved is required");
        }

        RequestEntity request = loadRequestOrThrow(requestId);
        requestRepository.lockById(requestId);
        RequestStatus persistedStatus = findPersistedStatusOrThrow(requestId);

        ReturnIssueEntity issue = returnIssueRepository.findByIdAndRequestId(issueId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Return issue with id " + issueId + " was not found for request " + requestId));

        String normalizedNotes = TextNormalizer.normalizeOptionalBounded(
                body.resolutionNotes(), MAX_RESOLUTION_NOTES_LENGTH, "Resolution notes");

        issue.setResolved(body.isResolved());
        issue.setResolutionNotes(normalizedNotes);
        returnIssueRepository.saveAndFlush(issue);

        boolean hasUnresolved = returnIssueRepository.existsByRequestIdAndIsResolvedFalse(requestId);
        if (persistedStatus == RequestStatus.DISPUTE && !hasUnresolved) {
            request.setStatus(RequestStatus.RETURNED);
            if (request.getReceivedByUserId() == null) {
                request.setReceivedByUserId(principal.id());
            }
            request = requestRepository.saveAndFlush(request);
            requestStatusHistoryService.recordTransition(
                    request,
                    RequestStatus.DISPUTE,
                    RequestStatus.RETURNED,
                    principal.id(),
                    normalizedNotes,
                    clock.instant()
            );
        } else if (persistedStatus == RequestStatus.RETURNED && hasUnresolved) {
            request.setStatus(RequestStatus.DISPUTE);
            request = requestRepository.saveAndFlush(request);
            requestStatusHistoryService.recordTransition(
                    request,
                    RequestStatus.RETURNED,
                    RequestStatus.DISPUTE,
                    principal.id(),
                    normalizedNotes,
                    clock.instant()
            );
        } else {
            request.setStatus(persistedStatus);
        }

        return requestDetailAssembler.assemble(request);
    }

    private List<ReturnIssueEntity> validateAndBuildIssues(
            RequestEntity request,
            List<ReturnIssueInputRequest> rawIssues,
            UserEntity reporter,
            Instant now
    ) {
        if (rawIssues == null || rawIssues.isEmpty()) {
            throw new BadRequestException("At least one return issue must be provided");
        }

        Map<Long, EquipmentUnitEntity> assignedUnitsById = requestItemUnitRepository
                .findAssignedUnitsByRequestId(request.getId())
                .stream()
                .collect(Collectors.toMap(EquipmentUnitEntity::getId, Function.identity(), (a, b) -> a));

        List<ReturnIssueEntity> entities = new ArrayList<>(rawIssues.size());
        for (ReturnIssueInputRequest item : rawIssues) {
            if (item == null) {
                throw new BadRequestException("Issue entry must not be null");
            }
            if (item.unitId() == null || item.unitId() <= 0) {
                throw new BadRequestException("Each issue must specify a positive unitId");
            }
            EquipmentUnitEntity unit = assignedUnitsById.get(item.unitId());
            if (unit == null) {
                throw new BadRequestException(
                        "Unit " + item.unitId() + " is not assigned to request " + request.getId());
            }
            if (item.issueType() == null) {
                throw new BadRequestException("Issue type is required");
            }

            String description = TextNormalizer.requireNonBlankBounded(
                    item.description(), MAX_DESCRIPTION_LENGTH, "Description");
            List<String> validatedPhotoUrls = validatePhotoUrls(item.photoUrls());

            ReturnIssueEntity issue = new ReturnIssueEntity();
            issue.setRequest(request);
            issue.setUnit(unit);
            issue.setReportedByUser(reporter);
            issue.setIssueType(item.issueType());
            issue.setDescription(description);
            issue.setPhotoUrls(validatedPhotoUrls);
            issue.setResolved(false);
            issue.setResolutionNotes(null);
            issue.setCreatedAt(now);
            entities.add(issue);
        }
        return entities;
    }

    private static List<String> validatePhotoUrls(List<String> rawPhotoUrls) {
        if (rawPhotoUrls == null) {
            return new ArrayList<>();
        }
        if (rawPhotoUrls.size() > MAX_PHOTO_URLS_PER_ISSUE) {
            throw new BadRequestException(
                    "At most " + MAX_PHOTO_URLS_PER_ISSUE + " photo URLs are allowed per issue");
        }
        List<String> validated = new ArrayList<>(rawPhotoUrls.size());
        for (String rawUrl : rawPhotoUrls) {
            String normalizedUrl = PhotoUrlValidator.normalizeAndValidate(rawUrl);
            if (normalizedUrl == null) {
                throw new BadRequestException("Photo URL must not be blank");
            }
            validated.add(normalizedUrl);
        }
        return validated;
    }

    private static void verifyPickupAccess(RequestEntity request, AuthenticatedUserPrincipal principal) {
        if (principal.id().equals(request.getUser().getId())
                || principal.hasRole(RoleCode.ADMIN)
                || principal.hasRole(RoleCode.CURATOR)) {
            return;
        }
        if (request.getEvent() != null && principal.hasEventCuratorAccess(request.getEvent().getId())) {
            return;
        }
        throw new ForbiddenException("You do not have permission to pick up this request");
    }

    private RequestEntity loadRequestOrThrow(Long requestId) {
        return requestRepository.findWithDetailsById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
    }

    private RequestStatus findPersistedStatusOrThrow(Long requestId) {
        return requestRepository.findStatusById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request with id " + requestId + " was not found"));
    }

    private static void validatePositiveId(Long id, String fieldName) {
        if (id == null || id <= 0) {
            throw new BadRequestException(fieldName + " must be a positive number");
        }
    }
}
