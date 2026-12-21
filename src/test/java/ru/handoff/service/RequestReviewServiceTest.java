package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.ApproveRequestRequest;
import ru.handoff.dto.RejectRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.UnitAssignmentRequest;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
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
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequestReviewServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T12:00:00Z");
    private static final Instant START = Instant.parse("2026-12-20T09:00:00Z");
    private static final Instant END = Instant.parse("2026-12-20T18:00:00Z");

    @Mock
    private RequestRepository requestRepository;
    @Mock
    private RequestItemRepository requestItemRepository;
    @Mock
    private RequestItemUnitRepository requestItemUnitRepository;
    @Mock
    private EquipmentModelRepository equipmentModelRepository;
    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;
    @Mock
    private RequestExtensionRepository requestExtensionRepository;
    @Mock
    private ReturnIssueRepository returnIssueRepository;
    @Mock
    private RequestStatusHistoryRepository requestStatusHistoryRepository;
    @Mock
    private RequestStatusHistoryService requestStatusHistoryService;
    @Mock
    private EquipmentUnitAvailabilityService availabilityService;
    @Mock
    private NotificationDispatchService notificationDispatchService;

    private RequestReviewService service;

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
        service = new RequestReviewService(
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

        lenient().when(requestExtensionRepository.findByRequestIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        lenient().when(returnIssueRepository.findByRequestIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
    }

    @Test
    void approveShouldEnforceAuth400_404_403_And409OnStatus() {
        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal otherEventCurator = principal(9L, RoleCode.EVENT_CURATOR, 99L);

        assertThatThrownBy(() -> service.approveRequest(10L, null, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.approveRequest(0L, null, curator))
                .isInstanceOf(BadRequestException.class);

        when(requestRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.approveRequest(404L, null, curator))
                .isInstanceOf(ResourceNotFoundException.class);

        UserEntity owner = user(7L, "Иван");
        EventEntity event = new EventEntity();
        event.setId(3L);
        RequestEntity pendingWithEvent = request(100L, owner, event, RequestStatus.PENDING);
        RequestEntity pendingNoEvent = request(101L, owner, null, RequestStatus.PENDING);
        RequestEntity alreadyApproved = request(102L, owner, null, RequestStatus.APPROVED);

        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(pendingWithEvent));
        when(requestRepository.findWithDetailsById(101L)).thenReturn(Optional.of(pendingNoEvent));
        when(requestRepository.findWithDetailsById(102L)).thenReturn(Optional.of(alreadyApproved));

        assertThatThrownBy(() -> service.approveRequest(100L, null, student))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.approveRequest(100L, null, otherEventCurator))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.approveRequest(101L, null, otherEventCurator))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.approveRequest(102L, null, curator))
                .isInstanceOf(ConflictException.class);

        // Concurrent status change after acquiring lock -> 409
        EquipmentModelEntity model = model(12L, "Epson", false);
        RequestItemEntity item = item(201L, pendingWithEvent, model, 1);
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of(item));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model));
        when(requestRepository.findStatusById(100L)).thenReturn(Optional.of(RequestStatus.APPROVED));

        assertThatThrownBy(() -> service.approveRequest(100L, null, curator))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(notificationDispatchService);
    }

    @Test
    void autoApproveShouldPrioritizeAuditoriumNonPersonalAdminAndAutoRejectOnlyInsufficientPending() {
        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        UserEntity s1 = user(7L, "Студент 1");
        UserEntity s2 = user(8L, "Студент 2");
        UserEntity s3 = user(9L, "Студент 3");

        EquipmentModelEntity model = model(12L, "Epson", false);
        StorageLocationEntity audLoc = location(1L, StorageLocationType.AUDITORIUM, "Коробка-Ауд");
        StorageLocationEntity homeLoc = location(2L, StorageLocationType.ADMIN_HOME, "Коробка-Дом");

        // In AUDITORIUM: 10=PERSONAL_ADMIN, 20=UNIVERSITY; in ADMIN_HOME: 30=UNIVERSITY
        // Auto-select order must prefer AUDITORIUM + non-PERSONAL_ADMIN (20) first!
        EquipmentUnitEntity audPersonal = unit(10L, model, OwnerInfo.PERSONAL_ADMIN, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity audUni = unit(20L, model, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity homeUni = unit(30L, model, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, homeLoc, false);

        RequestEntity winner = request(100L, s1, null, RequestStatus.PENDING);
        RequestItemEntity winnerItem = item(201L, winner, model, 1);

        // Competing R2 wants qty=3 (only 2 eligible left after unit 20 is reserved -> insufficient -> REJECTED)
        RequestEntity r2Insufficient = request(101L, s2, null, RequestStatus.PENDING);
        RequestItemEntity r2Item = item(202L, r2Insufficient, model, 3);

        // Competing R3 wants qty=2 (units 10 and 30 remain free -> 2 >= 2 -> stays PENDING!)
        RequestEntity r3StillFits = request(102L, s3, null, RequestStatus.PENDING);
        RequestItemEntity r3Item = item(203L, r3StillFits, model, 2);

        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(winner));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of(winnerItem));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model));
        when(requestRepository.findStatusById(100L)).thenReturn(Optional.of(RequestStatus.PENDING));
        when(availabilityService.findOccupiedUnitIds(START, END)).thenReturn(Set.of());
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(audPersonal, audUni, homeUni));
        when(requestRepository.saveAndFlush(any(RequestEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.findOverlappingPendingRequestsForModels(100L, START, END, List.of(12L)))
                .thenReturn(List.of(r2Insufficient, r3StillFits));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(101L, 102L)))
                .thenReturn(List.of(r2Item, r3Item));
        when(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(List.of(201L)))
                .thenReturn(List.of(link(301L, winnerItem, audUni)));

        RequestDetailDto result = service.approveRequest(100L, null, curator);

        assertThat(result.status()).isEqualTo(RequestStatus.APPROVED);
        assertThat(result.reviewedByUserId()).isEqualTo(2L);
        assertThat(result.reviewedAt()).isEqualTo(FIXED_NOW);
        assertThat(result.items().getFirst().assignedUnits()).extracting(u -> u.unitId()).containsExactly(20L);

        assertThat(r2Insufficient.getStatus()).isEqualTo(RequestStatus.REJECTED);
        assertThat(r2Insufficient.getRejectionReason()).isEqualTo(RequestReviewService.AUTO_REJECT_RESERVED_REASON);
        assertThat(r2Insufficient.getReviewedByUserId()).isNull();
        assertThat(r2Insufficient.getReviewedAt()).isEqualTo(FIXED_NOW);

        assertThat(r3StillFits.getStatus()).isEqualTo(RequestStatus.PENDING);

        verify(notificationDispatchService).dispatchRequestApprovedNotification(winner);
        verify(notificationDispatchService).dispatchRequestRejectedNotification(
                r2Insufficient, RequestReviewService.AUTO_REJECT_RESERVED_REASON);
        verify(notificationDispatchService, never()).dispatchRequestRejectedNotification(eq(r3StillFits), any());
    }

    @Test
    void autoApproveShouldRejectCuratorWith409WhenOnlyPersonalAdminAvailableAndAllowAdmin() {
        UserEntity student = user(7L, "Студент");
        EquipmentModelEntity model = model(12L, "Mac", false);
        StorageLocationEntity homeLoc = location(1L, StorageLocationType.ADMIN_HOME, "Дом");
        EquipmentUnitEntity personalUnit = unit(10L, model, OwnerInfo.PERSONAL_ADMIN, ConditionStatus.WORKING, homeLoc, false);

        RequestEntity req = request(100L, student, null, RequestStatus.PENDING);
        RequestItemEntity item = item(201L, req, model, 1);

        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(req));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of(item));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model));
        when(requestRepository.findStatusById(100L)).thenReturn(Optional.of(RequestStatus.PENDING));
        when(availabilityService.findOccupiedUnitIds(START, END)).thenReturn(Set.of());
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(personalUnit));

        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        assertThatThrownBy(() -> service.approveRequest(100L, new ApproveRequestRequest(List.of()), curator))
                .isInstanceOf(ConflictException.class);
        verify(requestItemUnitRepository, never()).saveAllAndFlush(anyList());

        // Same request succeeds for ADMIN
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);
        when(requestRepository.saveAndFlush(any(RequestEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.findOverlappingPendingRequestsForModels(100L, START, END, List.of(12L)))
                .thenReturn(List.of());
        when(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(List.of(201L)))
                .thenReturn(List.of(link(301L, item, personalUnit)));

        RequestDetailDto adminResult = service.approveRequest(100L, null, admin);
        assertThat(adminResult.status()).isEqualTo(RequestStatus.APPROVED);
        assertThat(adminResult.requiresOwnerApproval()).isTrue();
    }

    @Test
    void manualUnitAssignmentsShouldValidate400_404_409_AndApprove200() {
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);
        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        UserEntity student = user(7L, "Студент");

        EquipmentModelEntity model1 = model(12L, "Epson", false);
        EquipmentModelEntity otherModel = model(99L, "Cable", false);
        StorageLocationEntity audLoc = location(1L, StorageLocationType.AUDITORIUM, "Коробка 1");

        EquipmentUnitEntity workingUnit1 = unit(31L, model1, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity workingUnit2 = unit(32L, model1, OwnerInfo.PERSONAL_ADMIN, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity defectiveUnit = unit(33L, model1, OwnerInfo.UNIVERSITY, ConditionStatus.DEFECTIVE, audLoc, false);
        EquipmentUnitEntity wrongModelUnit = unit(34L, otherModel, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);

        RequestEntity req = request(100L, student, null, RequestStatus.PENDING);
        RequestItemEntity item1 = item(201L, req, model1, 1);

        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(req));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of(item1));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model1));
        when(requestRepository.findStatusById(100L)).thenReturn(Optional.of(RequestStatus.PENDING));
        when(availabilityService.findOccupiedUnitIds(START, END)).thenReturn(Set.of(31L));

        // 400: foreign requestItemId, duplicate requestItemId, quantity mismatch, duplicate unitId
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(999L, List.of(31L)))), admin))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.approveRequest(
                100L,
                new ApproveRequestRequest(List.of(
                        new UnitAssignmentRequest(201L, List.of(31L)),
                        new UnitAssignmentRequest(201L, List.of(32L)))),
                admin))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(31L, 32L)))), admin))
                .isInstanceOf(BadRequestException.class);

        RequestItemEntity itemQty2 = item(201L, req, model1, 2);
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of(itemQty2));
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(31L, 31L)))), admin))
                .isInstanceOf(BadRequestException.class);

        // Restore qty=1
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of(item1));

        // 404: missing unit
        when(equipmentUnitRepository.findWithDetailsByIdIn(Set.of(888L))).thenReturn(List.of());
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(888L)))), admin))
                .isInstanceOf(ResourceNotFoundException.class);

        // 400: unit belongs to another model
        when(equipmentUnitRepository.findWithDetailsByIdIn(Set.of(34L))).thenReturn(List.of(wrongModelUnit));
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(34L)))), admin))
                .isInstanceOf(BadRequestException.class);

        // 409: defective unit
        when(equipmentUnitRepository.findWithDetailsByIdIn(Set.of(33L))).thenReturn(List.of(defectiveUnit));
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(33L)))), admin))
                .isInstanceOf(ConflictException.class);

        // 409: occupied unit
        when(equipmentUnitRepository.findWithDetailsByIdIn(Set.of(31L))).thenReturn(List.of(workingUnit1));
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(31L)))), admin))
                .isInstanceOf(ConflictException.class);

        // 409: CURATOR manually assigns PERSONAL_ADMIN unit
        when(equipmentUnitRepository.findWithDetailsByIdIn(Set.of(32L))).thenReturn(List.of(workingUnit2));
        assertThatThrownBy(() -> service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(32L)))), curator))
                .isInstanceOf(ConflictException.class);

        // 200: ADMIN manually assigns PERSONAL_ADMIN unit
        when(requestRepository.saveAndFlush(any(RequestEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.findOverlappingPendingRequestsForModels(100L, START, END, List.of(12L)))
                .thenReturn(List.of());
        when(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(List.of(201L)))
                .thenReturn(List.of(link(301L, item1, workingUnit2)));

        RequestDetailDto approved = service.approveRequest(
                100L, new ApproveRequestRequest(List.of(new UnitAssignmentRequest(201L, List.of(32L)))), admin);
        assertThat(approved.status()).isEqualTo(RequestStatus.APPROVED);
        assertThat(approved.items().getFirst().assignedUnits()).extracting(u -> u.unitId()).containsExactly(32L);
    }

    @Test
    void rejectShouldValidateReasonAccessStatusAndDispatchNotification() {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal assignedEc = principal(5L, RoleCode.EVENT_CURATOR, 3L);

        assertThatThrownBy(() -> service.rejectRequest(10L, new RejectRequestRequest("reason"), null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.rejectRequest(0L, new RejectRequestRequest("reason"), curator))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.rejectRequest(10L, null, curator))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.rejectRequest(10L, new RejectRequestRequest("   "), curator))
                .isInstanceOf(BadRequestException.class);

        UserEntity owner = user(7L, "Иван");
        EventEntity event = new EventEntity();
        event.setId(3L);
        RequestEntity pending = request(100L, owner, event, RequestStatus.PENDING);

        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(pending));
        assertThatThrownBy(() -> service.rejectRequest(100L, new RejectRequestRequest("Причина"), student))
                .isInstanceOf(ForbiddenException.class);

        when(requestRepository.findStatusById(100L)).thenReturn(Optional.of(RequestStatus.APPROVED));
        assertThatThrownBy(() -> service.rejectRequest(100L, new RejectRequestRequest("Причина"), assignedEc))
                .isInstanceOf(ConflictException.class);

        when(requestRepository.findStatusById(100L)).thenReturn(Optional.of(RequestStatus.PENDING));
        when(requestRepository.saveAndFlush(any(RequestEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(100L))).thenReturn(List.of());

        RequestDetailDto dto = service.rejectRequest(100L, new RejectRequestRequest("  Нет свободной аудитории  "), assignedEc);
        assertThat(dto.status()).isEqualTo(RequestStatus.REJECTED);
        assertThat(dto.rejectionReason()).isEqualTo("Нет свободной аудитории");
        assertThat(dto.reviewedByUserId()).isEqualTo(5L);
        assertThat(dto.reviewedAt()).isEqualTo(FIXED_NOW);
        verify(notificationDispatchService).dispatchRequestRejectedNotification(pending, "Нет свободной аудитории");
    }

    private static AuthenticatedUserPrincipal principal(Long id, RoleCode roleCode, Long eventId) {
        return new AuthenticatedUserPrincipal(
                id,
                roleCode.name().toLowerCase() + "@handoff.local",
                "User " + id,
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, eventId, Instant.now().minusSeconds(60), null))
        );
    }

    private static UserEntity user(Long id, String fullName) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setFullName(fullName);
        u.setActive(true);
        return u;
    }

    private static EquipmentModelEntity model(Long id, String name, boolean blocked) {
        EquipmentModelEntity m = new EquipmentModelEntity();
        m.setId(id);
        m.setName(name);
        m.setBookingBlocked(blocked);
        return m;
    }

    private static StorageLocationEntity location(Long id, StorageLocationType type, String boxNumber) {
        StorageLocationEntity loc = new StorageLocationEntity();
        loc.setId(id);
        loc.setLocationType(type);
        loc.setRoom("D734");
        loc.setBoxNumber(boxNumber);
        return loc;
    }

    private static EquipmentUnitEntity unit(
            Long id,
            EquipmentModelEntity model,
            OwnerInfo ownerInfo,
            ConditionStatus conditionStatus,
            StorageLocationEntity loc,
            boolean blocked
    ) {
        EquipmentUnitEntity u = new EquipmentUnitEntity();
        u.setId(id);
        u.setModel(model);
        u.setInventoryNumber("INV-" + id);
        u.setOwnerInfo(ownerInfo);
        u.setConditionStatus(conditionStatus);
        u.setStorageLocation(loc);
        u.setBookingBlocked(blocked);
        return u;
    }

    private static RequestEntity request(Long id, UserEntity user, EventEntity event, RequestStatus status) {
        RequestEntity req = new RequestEntity();
        req.setId(id);
        req.setUser(user);
        req.setEvent(event);
        req.setPurpose("Защита");
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(START);
        req.setEndDate(END);
        req.setStatus(status);
        req.setCreatedAt(FIXED_NOW.minusSeconds(3600));
        return req;
    }

    private static RequestItemEntity item(Long id, RequestEntity req, EquipmentModelEntity model, int qty) {
        RequestItemEntity item = new RequestItemEntity();
        item.setId(id);
        item.setRequest(req);
        item.setModel(model);
        item.setQuantity(qty);
        return item;
    }

    private static RequestItemUnitEntity link(Long id, RequestItemEntity item, EquipmentUnitEntity unit) {
        RequestItemUnitEntity link = new RequestItemUnitEntity();
        link.setId(id);
        link.setRequestItem(item);
        link.setUnit(unit);
        return link;
    }
}
