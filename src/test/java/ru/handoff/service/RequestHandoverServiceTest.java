package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.ResolveReturnIssueRequest;
import ru.handoff.dto.ReturnIssueInputRequest;
import ru.handoff.dto.ReturnRequestRequest;
import ru.handoff.dto.VerifyReturnRequest;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.ReturnIssueType;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.ReturnIssueRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequestHandoverServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T00:00:00Z");
    private static final Instant START_DATE = Instant.parse("2026-12-20T09:00:00Z");
    private static final Instant END_DATE = Instant.parse("2026-12-20T18:00:00Z");

    @Mock
    private RequestRepository requestRepository;
    @Mock
    private RequestItemRepository requestItemRepository;
    @Mock
    private RequestItemUnitRepository requestItemUnitRepository;
    @Mock
    private ReturnIssueRepository returnIssueRepository;
    @Mock
    private RequestStatusHistoryRepository requestStatusHistoryRepository;
    @Mock
    private RequestStatusHistoryService requestStatusHistoryService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private RequestExtensionRepository requestExtensionRepository;
    @Mock
    private EquipmentModelRepository equipmentModelRepository;
    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;
    @Mock
    private NotificationDispatchService notificationDispatchService;
    @Mock
    private EquipmentUnitAvailabilityService availabilityService;

    private RequestHandoverService service;

    @BeforeEach
    void setUp() {
        RequestDetailAssembler assembler = new RequestDetailAssembler(
                requestItemRepository,
                requestItemUnitRepository,
                requestExtensionRepository,
                returnIssueRepository,
                requestStatusHistoryRepository,
                equipmentUnitRepository,
                availabilityService
        );
        RequestReviewService reviewService = new RequestReviewService(
                requestRepository,
                requestItemRepository,
                requestItemUnitRepository,
                equipmentModelRepository,
                equipmentUnitRepository,
                availabilityService,
                notificationDispatchService,
                requestStatusHistoryService,
                assembler,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        service = new RequestHandoverService(
                requestRepository,
                requestItemUnitRepository,
                returnIssueRepository,
                userRepository,
                reviewService,
                requestStatusHistoryService,
                assembler,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        lenient().when(requestExtensionRepository.findByRequestIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        lenient().when(returnIssueRepository.findByRequestIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        lenient().when(requestItemRepository.findByRequestIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        lenient().when(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
    }

    @Test
    void pickupShouldValidateAuthIdsNotFoundAccessStatusAndStartDate() {
        AuthenticatedUserPrincipal initiator = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal otherStudent = principal(99L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);
        AuthenticatedUserPrincipal eventCurator = principal(20L, RoleCode.EVENT_CURATOR, 3L);
        AuthenticatedUserPrincipal wrongEventCurator = principal(21L, RoleCode.EVENT_CURATOR, 999L);

        assertThatThrownBy(() -> service.pickupRequest(104L, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.pickupRequest(0L, initiator))
                .isInstanceOf(BadRequestException.class);

        when(requestRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.pickupRequest(404L, initiator))
                .isInstanceOf(ResourceNotFoundException.class);

        RequestEntity approved = buildRequest(104L, 7L, 3L, RequestStatus.APPROVED, START_DATE);
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(approved));

        assertThatThrownBy(() -> service.pickupRequest(104L, otherStudent))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.pickupRequest(104L, wrongEventCurator))
                .isInstanceOf(ForbiddenException.class);

        // Wrong status -> 409
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.PENDING));
        assertThatThrownBy(() -> service.pickupRequest(104L, initiator))
                .isInstanceOf(ConflictException.class);

        // Before startDate (startDate is 2026-12-21, clock is 2026-12-20) -> 409
        RequestEntity futureReq = buildRequest(105L, 7L, 3L, RequestStatus.APPROVED,
                Instant.parse("2026-12-21T09:00:00Z"));
        when(requestRepository.findWithDetailsById(105L)).thenReturn(Optional.of(futureReq));
        when(requestRepository.findStatusById(105L)).thenReturn(Optional.of(RequestStatus.APPROVED));
        assertThatThrownBy(() -> service.pickupRequest(105L, initiator))
                .isInstanceOf(ConflictException.class);

        // At 00:00 UTC on the exact startDate day (even though startDate is 09:00 UTC) -> allowed for initiator/staff
        for (AuthenticatedUserPrincipal actor : List.of(initiator, curator, admin, eventCurator)) {
            RequestEntity req = buildRequest(106L, 7L, 3L, RequestStatus.APPROVED, START_DATE);
            when(requestRepository.findWithDetailsById(106L)).thenReturn(Optional.of(req));
            when(requestRepository.findStatusById(106L)).thenReturn(Optional.of(RequestStatus.APPROVED));
            when(requestRepository.saveAndFlush(req)).thenReturn(req);

            RequestDetailDto result = service.pickupRequest(106L, actor);
            assertThat(result.status()).isEqualTo(RequestStatus.ISSUED);
            assertThat(result.actualIssuedAt()).isEqualTo(FIXED_NOW);
            assertThat(result.issuedByUserId()).isEqualTo(actor.id());
        }
    }

    @Test
    void returnRequestShouldAllowOnlyInitiatorAndHandleStatusesAndClockEdge() {
        AuthenticatedUserPrincipal initiator = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal otherStudent = principal(99L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);

        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(false, null), null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.returnRequest(104L, null, initiator))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(null, null), initiator))
                .isInstanceOf(BadRequestException.class);

        RequestEntity issued = buildRequest(104L, 7L, 3L, RequestStatus.ISSUED, START_DATE);
        issued.setActualIssuedAt(FIXED_NOW.plusSeconds(120)); // later than clock to test clamp >= actualIssuedAt
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(issued));

        // Even CURATOR and ADMIN cannot return on behalf of initiator -> 403
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(false, null), otherStudent))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(false, null), curator))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(false, null), admin))
                .isInstanceOf(ForbiddenException.class);

        // Wrong status -> 409
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.APPROVED));
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(false, null), initiator))
                .isInstanceOf(ConflictException.class);

        // hasIssues=false with non-empty issues -> 400
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        List<ReturnIssueInputRequest> nonEmpty = List.of(
                new ReturnIssueInputRequest(31L, ReturnIssueType.DAMAGE, "Царапина", List.of()));
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(false, nonEmpty), initiator))
                .isInstanceOf(BadRequestException.class);

        // ISSUED + hasIssues=false -> RETURNED, receivedByUserId=null, actualReturnedAt clamped >= actualIssuedAt
        when(requestRepository.saveAndFlush(issued)).thenReturn(issued);
        RequestDetailDto returned = service.returnRequest(104L, new ReturnRequestRequest(false, List.of()), initiator);
        assertThat(returned.status()).isEqualTo(RequestStatus.RETURNED);
        assertThat(returned.isReturnVerified()).isFalse();
        assertThat(returned.receivedByUserId()).isNull();
        assertThat(returned.actualReturnedAt()).isEqualTo(issued.getActualIssuedAt());

        // OVERDUE + hasIssues=false -> RETURNED
        RequestEntity overdue = buildRequest(105L, 7L, null, RequestStatus.OVERDUE, START_DATE);
        overdue.setActualIssuedAt(FIXED_NOW.minusSeconds(3600));
        when(requestRepository.findWithDetailsById(105L)).thenReturn(Optional.of(overdue));
        when(requestRepository.findStatusById(105L)).thenReturn(Optional.of(RequestStatus.OVERDUE));
        when(requestRepository.saveAndFlush(overdue)).thenReturn(overdue);

        RequestDetailDto overdueReturned = service.returnRequest(105L, new ReturnRequestRequest(false, null), initiator);
        assertThat(overdueReturned.status()).isEqualTo(RequestStatus.RETURNED);
        assertThat(overdueReturned.actualReturnedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void returnRequestWithIssuesShouldValidateUnitAndPhotoUrlsAndCreateDispute() {
        AuthenticatedUserPrincipal initiator = principal(7L, RoleCode.STUDENT, null);
        RequestEntity issued = buildRequest(104L, 7L, null, RequestStatus.ISSUED, START_DATE);
        EquipmentUnitEntity assignedUnit = buildUnit(31L);
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(issued));
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(104L)).thenReturn(List.of(assignedUnit));

        // Empty or null issues when hasIssues=true -> 400
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(true, null), initiator))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(true, List.of()), initiator))
                .isInstanceOf(BadRequestException.class);

        // Foreign unitId -> 400
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(true, List.of(
                new ReturnIssueInputRequest(999L, ReturnIssueType.DAMAGE, "Чужой", List.of()))), initiator))
                .isInstanceOf(BadRequestException.class);

        // Unsafe photo URLs (XSS, data URI, path traversal, blank, null, >10) -> 400
        for (String badUrl : List.of("javascript:alert(1)", "data:text/html,<script>", "../secret.jpg", "   ")) {
            assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(true, List.of(
                    new ReturnIssueInputRequest(31L, ReturnIssueType.DAMAGE, "Сколы", List.of(badUrl)))), initiator))
                    .isInstanceOf(BadRequestException.class);
        }
        List<String> listWithNull = new ArrayList<>();
        listWithNull.add(null);
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(true, List.of(
                new ReturnIssueInputRequest(31L, ReturnIssueType.DAMAGE, "Сколы", listWithNull))), initiator))
                .isInstanceOf(BadRequestException.class);

        List<String> elevenUrls = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            elevenUrls.add("issues/photo-" + i + ".jpg");
        }
        assertThatThrownBy(() -> service.returnRequest(104L, new ReturnRequestRequest(true, List.of(
                new ReturnIssueInputRequest(31L, ReturnIssueType.DAMAGE, "Сколы", elevenUrls))), initiator))
                .isInstanceOf(BadRequestException.class);

        // Valid issue with valid URLs -> DISPUTE + saved issue
        when(returnIssueRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> {
            List<ReturnIssueEntity> saved = inv.getArgument(0);
            saved.getFirst().setId(55L);
            return saved;
        });
        when(requestRepository.saveAndFlush(issued)).thenReturn(issued);

        ReturnIssueInputRequest validIssue = new ReturnIssueInputRequest(
                31L, ReturnIssueType.DAMAGE, "  Треснул корпус  ", List.of("https://cdn.example.com/a.jpg", "issues/b.jpg"));
        RequestDetailDto dispute = service.returnRequest(104L, new ReturnRequestRequest(true, List.of(validIssue)), initiator);

        assertThat(dispute.status()).isEqualTo(RequestStatus.DISPUTE);
        verify(returnIssueRepository).saveAllAndFlush(anyList());
    }

    @Test
    void verifyReturnShouldEnforceAccessSingleVerificationAndBranches() {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal otherEventCurator = principal(21L, RoleCode.EVENT_CURATOR, 999L);

        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(true, null), null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(null, null), curator))
                .isInstanceOf(BadRequestException.class);

        RequestEntity returnedReq = buildRequest(104L, 7L, 3L, RequestStatus.RETURNED, START_DATE);
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(returnedReq));

        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(true, null), student))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(true, null), otherEventCurator))
                .isInstanceOf(ForbiddenException.class);

        // Not RETURNED -> 409
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(true, null), curator))
                .isInstanceOf(ConflictException.class);

        // Already verified via DB flag -> 409
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.RETURNED));
        when(requestRepository.isReturnReceivedById(104L)).thenReturn(Optional.of(true));
        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(true, null), curator))
                .isInstanceOf(ConflictException.class);

        // isComplete=true with non-empty issues -> 400
        when(requestRepository.isReturnReceivedById(104L)).thenReturn(Optional.of(false));
        List<ReturnIssueInputRequest> issues = List.of(
                new ReturnIssueInputRequest(31L, ReturnIssueType.MISSING_PART, "Нет пульта", null));
        assertThatThrownBy(() -> service.verifyReturn(104L, new VerifyReturnRequest(true, issues), curator))
                .isInstanceOf(BadRequestException.class);

        // isComplete=true -> RETURNED + isReturnVerified=true
        when(requestRepository.saveAndFlush(returnedReq)).thenReturn(returnedReq);
        RequestDetailDto verified = service.verifyReturn(104L, new VerifyReturnRequest(true, List.of()), curator);
        assertThat(verified.status()).isEqualTo(RequestStatus.RETURNED);
        assertThat(verified.isReturnVerified()).isTrue();
        assertThat(verified.receivedByUserId()).isEqualTo(curator.id());

        // isComplete=false with empty issues -> 400
        RequestEntity returnedReq2 = buildRequest(105L, 7L, null, RequestStatus.RETURNED, START_DATE);
        when(requestRepository.findWithDetailsById(105L)).thenReturn(Optional.of(returnedReq2));
        when(requestRepository.findStatusById(105L)).thenReturn(Optional.of(RequestStatus.RETURNED));
        when(requestRepository.isReturnReceivedById(105L)).thenReturn(Optional.of(false));
        assertThatThrownBy(() -> service.verifyReturn(105L, new VerifyReturnRequest(false, List.of()), curator))
                .isInstanceOf(BadRequestException.class);

        // isComplete=false with valid issue -> DISPUTE + receivedByUserId=curator.id
        UserEntity curatorEntity = buildUser(8L);
        EquipmentUnitEntity unit = buildUnit(31L);
        when(userRepository.findById(8L)).thenReturn(Optional.of(curatorEntity));
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(105L)).thenReturn(List.of(unit));
        when(returnIssueRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(returnedReq2)).thenReturn(returnedReq2);

        RequestDetailDto dispute = service.verifyReturn(105L, new VerifyReturnRequest(false, issues), curator);
        assertThat(dispute.status()).isEqualTo(RequestStatus.DISPUTE);
        assertThat(dispute.receivedByUserId()).isEqualTo(8L);
        assertThat(dispute.isReturnVerified()).isFalse();
        verify(returnIssueRepository).saveAllAndFlush(anyList());
    }

    @Test
    void resolveReturnIssueShouldRequireAdminProtectAgainstIdorAndAutoTransitionDisputeAndReturned() {
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal eventCurator = principal(20L, RoleCode.EVENT_CURATOR, 3L);

        ResolveReturnIssueRequest resolveBody = new ResolveReturnIssueRequest(true, "  Студент возместил кабель  ");

        assertThatThrownBy(() -> service.resolveReturnIssue(104L, 55L, resolveBody, null))
                .isInstanceOf(UnauthorizedException.class);
        for (AuthenticatedUserPrincipal nonAdmin : List.of(curator, student, eventCurator)) {
            assertThatThrownBy(() -> service.resolveReturnIssue(104L, 55L, resolveBody, nonAdmin))
                    .isInstanceOf(ForbiddenException.class);
        }
        verifyNoInteractions(requestRepository, returnIssueRepository);

        assertThatThrownBy(() -> service.resolveReturnIssue(104L, 0L, resolveBody, admin))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.resolveReturnIssue(104L, 55L, new ResolveReturnIssueRequest(null, null), admin))
                .isInstanceOf(BadRequestException.class);

        RequestEntity disputeReq = buildRequest(104L, 7L, 3L, RequestStatus.DISPUTE, START_DATE);
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(disputeReq));
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.DISPUTE));
        when(returnIssueRepository.findByIdAndRequestId(999L, 104L)).thenReturn(Optional.empty());

        // IDOR: issue from another request -> 404
        assertThatThrownBy(() -> service.resolveReturnIssue(104L, 999L, resolveBody, admin))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(returnIssueRepository, never()).saveAndFlush(any());

        ReturnIssueEntity issue1 = new ReturnIssueEntity();
        issue1.setId(55L);
        issue1.setRequest(disputeReq);
        issue1.setUnit(buildUnit(31L));
        issue1.setReportedByUser(buildUser(8L));
        issue1.setIssueType(ReturnIssueType.MISSING_PART);
        issue1.setDescription("Нет кабеля");
        issue1.setResolved(false);
        issue1.setCreatedAt(FIXED_NOW);

        ReturnIssueEntity issue2 = new ReturnIssueEntity();
        issue2.setId(56L);
        issue2.setRequest(disputeReq);
        issue2.setUnit(buildUnit(31L));
        issue2.setReportedByUser(buildUser(8L));
        issue2.setIssueType(ReturnIssueType.DAMAGE);
        issue2.setDescription("Царапина");
        issue2.setResolved(false);
        issue2.setCreatedAt(FIXED_NOW);

        when(returnIssueRepository.findByIdAndRequestId(55L, 104L)).thenReturn(Optional.of(issue1));
        when(returnIssueRepository.findByIdAndRequestId(56L, 104L)).thenReturn(Optional.of(issue2));
        when(returnIssueRepository.saveAndFlush(any(ReturnIssueEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(returnIssueRepository.findByRequestIdInOrderByIdAsc(List.of(104L))).thenReturn(List.of(issue1, issue2));
        when(requestRepository.saveAndFlush(disputeReq)).thenReturn(disputeReq);

        // Resolving 1st of 2 issues keeps DISPUTE status
        when(returnIssueRepository.existsByRequestIdAndIsResolvedFalse(104L)).thenReturn(true);
        RequestDetailDto partial = service.resolveReturnIssue(104L, 55L, resolveBody, admin);
        assertThat(partial.status()).isEqualTo(RequestStatus.DISPUTE);
        assertThat(issue1.isResolved()).isTrue();
        assertThat(issue1.getResolutionNotes()).isEqualTo("Студент возместил кабель");
        verify(requestStatusHistoryService, never()).recordTransition(
                any(), any(), any(), any(), any(), any());

        // Resolving 2nd (last) issue auto-transitions DISPUTE -> RETURNED and sets receivedByUserId=admin when null
        when(returnIssueRepository.existsByRequestIdAndIsResolvedFalse(104L)).thenReturn(false);
        RequestDetailDto autoReturned = service.resolveReturnIssue(
                104L, 56L, new ResolveReturnIssueRequest(true, "Царапина устранена"), admin);
        assertThat(autoReturned.status()).isEqualTo(RequestStatus.RETURNED);
        assertThat(autoReturned.receivedByUserId()).isEqualTo(admin.id());
        assertThat(autoReturned.isReturnVerified()).isTrue();
        verify(requestStatusHistoryService).recordTransition(
                disputeReq, RequestStatus.DISPUTE, RequestStatus.RETURNED, admin.id(), "Царапина устранена", FIXED_NOW);

        // Reopening issue on RETURNED auto-transitions RETURNED -> DISPUTE
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.RETURNED));
        when(returnIssueRepository.existsByRequestIdAndIsResolvedFalse(104L)).thenReturn(true);
        RequestDetailDto reopened = service.resolveReturnIssue(
                104L, 56L, new ResolveReturnIssueRequest(false, "Переоткрыт спор"), admin);
        assertThat(reopened.status()).isEqualTo(RequestStatus.DISPUTE);
        verify(requestStatusHistoryService).recordTransition(
                disputeReq, RequestStatus.RETURNED, RequestStatus.DISPUTE, admin.id(), "Переоткрыт спор", FIXED_NOW);

        // When receivedByUserId is already set (e.g., curator verified earlier), resolving preserves it
        disputeReq.setReceivedByUserId(8L);
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.DISPUTE));
        when(returnIssueRepository.existsByRequestIdAndIsResolvedFalse(104L)).thenReturn(false);
        RequestDetailDto preservedVerifier = service.resolveReturnIssue(
                104L, 56L, new ResolveReturnIssueRequest(true, "Повторно закрыт"), admin);
        assertThat(preservedVerifier.status()).isEqualTo(RequestStatus.RETURNED);
        assertThat(preservedVerifier.receivedByUserId()).isEqualTo(8L);
        assertThat(preservedVerifier.isReturnVerified()).isTrue();
    }

    private static RequestEntity buildRequest(
            Long id,
            Long userId,
            Long eventId,
            RequestStatus status,
            Instant startDate
    ) {
        RequestEntity req = new RequestEntity();
        req.setId(id);
        req.setUser(buildUser(userId));
        if (eventId != null) {
            EventEntity event = new EventEntity();
            event.setId(eventId);
            event.setTitle("Мероприятие");
            req.setEvent(event);
        }
        req.setPurpose("Тест");
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(END_DATE);
        req.setStatus(status);
        req.setCreatedAt(FIXED_NOW.minusSeconds(3600));
        return req;
    }

    private static UserEntity buildUser(Long id) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setEmail("user" + id + "@handoff.local");
        user.setFullName("User " + id);
        return user;
    }

    private static EquipmentUnitEntity buildUnit(Long unitId) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setId(unitId);
        unit.setInventoryNumber("INV-" + unitId);
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setConditionStatus(ConditionStatus.WORKING);
        StorageLocationEntity loc = new StorageLocationEntity();
        loc.setId(1L);
        loc.setLocationType(StorageLocationType.AUDITORIUM);
        loc.setRoom("D734");
        unit.setStorageLocation(loc);
        return unit;
    }

    private static AuthenticatedUserPrincipal principal(Long id, RoleCode roleCode, Long eventId) {
        return new AuthenticatedUserPrincipal(
                id,
                roleCode.name().toLowerCase() + id + "@handoff.local",
                "Test " + roleCode.name(),
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, eventId, Instant.now().minusSeconds(60), null))
        );
    }
}
