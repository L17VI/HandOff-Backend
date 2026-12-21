package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.CreateExtensionRequest;
import ru.handoff.dto.RejectRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.SettingValueType;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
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
class RequestCancellationAndExtensionServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final Instant START_DATE = Instant.parse("2026-12-19T09:00:00Z");
    private static final Instant END_DATE = Instant.parse("2026-12-20T18:00:00Z");
    private static final Instant NEW_END_DATE = Instant.parse("2026-12-22T18:00:00Z");

    @Mock
    private RequestRepository requestRepository;
    @Mock
    private RequestItemRepository requestItemRepository;
    @Mock
    private RequestItemUnitRepository requestItemUnitRepository;
    @Mock
    private RequestExtensionRepository requestExtensionRepository;
    @Mock
    private EquipmentModelRepository equipmentModelRepository;
    @Mock
    private BookingSettingRepository bookingSettingRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private EquipmentUnitAvailabilityService availabilityService;
    @Mock
    private NotificationDispatchService notificationDispatchService;
    @Mock
    private ReturnIssueRepository returnIssueRepository;
    @Mock
    private RequestStatusHistoryRepository requestStatusHistoryRepository;
    @Mock
    private RequestStatusHistoryService requestStatusHistoryService;
    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;

    private RequestCancellationAndExtensionService service;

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
        service = new RequestCancellationAndExtensionService(
                requestRepository,
                requestItemRepository,
                requestItemUnitRepository,
                requestExtensionRepository,
                equipmentModelRepository,
                bookingSettingRepository,
                userRepository,
                availabilityService,
                notificationDispatchService,
                reviewService,
                requestStatusHistoryService,
                assembler,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        lenient().when(requestItemRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        lenient().when(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        lenient().when(requestExtensionRepository.findByRequestIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        lenient().when(returnIssueRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        lenient().when(requestRepository.saveAndFlush(any(RequestEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        lenient().when(requestExtensionRepository.saveAndFlush(any(RequestExtensionEntity.class)))
                .thenAnswer(inv -> {
                    RequestExtensionEntity ext = inv.getArgument(0);
                    if (ext.getId() == null) {
                        ext.setId(500L);
                    }
                    return ext;
                });
        lenient().when(bookingSettingRepository.findById(EffectiveBookingLimitsResolver.ALLOW_STUDENT_EXTENSIONS_KEY))
                .thenReturn(Optional.of(setting(EffectiveBookingLimitsResolver.ALLOW_STUDENT_EXTENSIONS_KEY, "true",
                        SettingValueType.BOOLEAN)));
    }

    @Test
    void cancelShouldAllowPendingAndApprovedAndReleaseUnitsOnlyForApproved() {
        UserEntity owner = user(7L, false, true);
        AuthenticatedUserPrincipal ownerPrincipal = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curatorPrincipal = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal adminPrincipal = principal(1L, RoleCode.ADMIN, null);
        EventEntity event = event(3L);
        AuthenticatedUserPrincipal matchingEventCurator = principal(20L, RoleCode.EVENT_CURATOR, 3L);

        RequestEntity pending = request(101L, owner, event, RequestStatus.PENDING);
        when(requestRepository.findWithDetailsById(101L)).thenReturn(Optional.of(pending));
        when(requestRepository.findStatusById(101L)).thenReturn(Optional.of(RequestStatus.PENDING));

        RequestDetailDto cancelledPending = service.cancelRequest(101L, ownerPrincipal);
        assertThat(cancelledPending.status()).isEqualTo(RequestStatus.CANCELLED);
        verify(requestItemUnitRepository, never()).deleteByRequestId(101L);

        RequestEntity approved = request(102L, owner, event, RequestStatus.APPROVED);
        when(requestRepository.findWithDetailsById(102L)).thenReturn(Optional.of(approved));
        when(requestRepository.findStatusById(102L)).thenReturn(Optional.of(RequestStatus.APPROVED));

        RequestDetailDto cancelledApproved = service.cancelRequest(102L, matchingEventCurator);
        assertThat(cancelledApproved.status()).isEqualTo(RequestStatus.CANCELLED);
        verify(requestItemUnitRepository).deleteByRequestId(102L);

        RequestEntity pendingForCurator = request(103L, owner, event, RequestStatus.PENDING);
        when(requestRepository.findWithDetailsById(103L)).thenReturn(Optional.of(pendingForCurator));
        when(requestRepository.findStatusById(103L)).thenReturn(Optional.of(RequestStatus.PENDING));
        assertThat(service.cancelRequest(103L, curatorPrincipal).status()).isEqualTo(RequestStatus.CANCELLED);

        RequestEntity approvedForAdmin = request(104L, owner, null, RequestStatus.APPROVED);
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(approvedForAdmin));
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.APPROVED));
        assertThat(service.cancelRequest(104L, adminPrincipal).status()).isEqualTo(RequestStatus.CANCELLED);
        verify(requestItemUnitRepository).deleteByRequestId(104L);
    }

    @Test
    void cancelShouldRejectUnauthorizedForbiddenNotFoundBadIdAndNonCancellableStatuses() {
        UserEntity owner = user(7L, false, true);
        EventEntity event = event(3L);
        AuthenticatedUserPrincipal otherStudent = principal(99L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal foreignEventCurator = principal(21L, RoleCode.EVENT_CURATOR, 999L);

        assertThatThrownBy(() -> service.cancelRequest(101L, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.cancelRequest(0L, otherStudent))
                .isInstanceOf(BadRequestException.class);
        when(requestRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.cancelRequest(404L, otherStudent))
                .isInstanceOf(ResourceNotFoundException.class);

        RequestEntity pending = request(101L, owner, event, RequestStatus.PENDING);
        when(requestRepository.findWithDetailsById(101L)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.cancelRequest(101L, otherStudent))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.cancelRequest(101L, foreignEventCurator))
                .isInstanceOf(ForbiddenException.class);

        for (RequestStatus blockedStatus : List.of(
                RequestStatus.ISSUED, RequestStatus.OVERDUE, RequestStatus.RETURNED,
                RequestStatus.DISPUTE, RequestStatus.REJECTED, RequestStatus.CANCELLED, RequestStatus.EXPIRED)) {
            RequestEntity req = request(200L + blockedStatus.ordinal(), owner, event, blockedStatus);
            when(requestRepository.findWithDetailsById(req.getId())).thenReturn(Optional.of(req));
            when(requestRepository.findStatusById(req.getId())).thenReturn(Optional.of(blockedStatus));

            assertThatThrownBy(() -> service.cancelRequest(req.getId(), principal(7L, RoleCode.STUDENT, null)))
                    .isInstanceOf(ConflictException.class);
        }
    }

    @Test
    void createExtensionShouldEnforceInitiatorOnlyInactiveSettingsStatusPendingFlagAndDates() {
        UserEntity owner = user(7L, false, true);
        UserEntity inactiveOwner = user(7L, false, false);
        UserEntity curatorUser = user(8L, false, true);
        AuthenticatedUserPrincipal ownerPrincipal = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal otherStudent = principal(99L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curatorPrincipal = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal adminPrincipal = principal(1L, RoleCode.ADMIN, null);

        CreateExtensionRequest validBody = new CreateExtensionRequest("2026-12-22", "Нужно ещё два дня");

        assertThatThrownBy(() -> service.createExtension(104L, validBody, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.createExtension(-1L, validBody, ownerPrincipal))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createExtension(104L, null, ownerPrincipal))
                .isInstanceOf(BadRequestException.class);

        when(userRepository.findById(7L)).thenReturn(Optional.of(inactiveOwner));
        assertThatThrownBy(() -> service.createExtension(104L, validBody, ownerPrincipal))
                .isInstanceOf(ForbiddenException.class);

        when(userRepository.findById(7L)).thenReturn(Optional.of(owner));
        when(userRepository.findById(8L)).thenReturn(Optional.of(curatorUser));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L, false, true)));
        when(userRepository.findById(99L)).thenReturn(Optional.of(user(99L, false, true)));

        RequestEntity issued = request(104L, owner, null, RequestStatus.ISSUED);
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(issued));

        // Only initiator can create extension
        assertThatThrownBy(() -> service.createExtension(104L, validBody, otherStudent))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.createExtension(104L, validBody, curatorPrincipal))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.createExtension(104L, validBody, adminPrincipal))
                .isInstanceOf(ForbiddenException.class);

        // allow_student_extensions = false -> 409
        when(bookingSettingRepository.findById(EffectiveBookingLimitsResolver.ALLOW_STUDENT_EXTENSIONS_KEY))
                .thenReturn(Optional.of(setting(EffectiveBookingLimitsResolver.ALLOW_STUDENT_EXTENSIONS_KEY, "false",
                        SettingValueType.BOOLEAN)));
        assertThatThrownBy(() -> service.createExtension(104L, validBody, ownerPrincipal))
                .isInstanceOf(ConflictException.class);

        when(bookingSettingRepository.findById(EffectiveBookingLimitsResolver.ALLOW_STUDENT_EXTENSIONS_KEY))
                .thenReturn(Optional.of(setting(EffectiveBookingLimitsResolver.ALLOW_STUDENT_EXTENSIONS_KEY, "true",
                        SettingValueType.BOOLEAN)));

        EquipmentModelEntity model = model(12L, "Проектор", null);
        RequestItemEntity item = item(201L, issued, model, 1);
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(104L))).thenReturn(List.of(item));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model));

        // Non-ISSUED/OVERDUE -> 409
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.APPROVED));
        assertThatThrownBy(() -> service.createExtension(104L, validBody, ownerPrincipal))
                .isInstanceOf(ConflictException.class);

        // hasPendingExtension = true -> 409
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        when(requestRepository.findHasPendingExtensionById(104L)).thenReturn(Optional.of(true));
        assertThatThrownBy(() -> service.createExtension(104L, validBody, ownerPrincipal))
                .isInstanceOf(ConflictException.class);

        // newEndDate <= current endDate -> 400
        when(requestRepository.findHasPendingExtensionById(104L)).thenReturn(Optional.of(false));
        assertThatThrownBy(() -> service.createExtension(
                104L, new CreateExtensionRequest("2026-12-20T18:00:00Z", "Причина"), ownerPrincipal))
                .isInstanceOf(BadRequestException.class);

        // newEndDate <= now even if after old endDate -> 400
        RequestEntity pastOverdue = request(105L, owner, null, RequestStatus.OVERDUE);
        pastOverdue.setStartDate(Instant.parse("2026-12-10T09:00:00Z"));
        pastOverdue.setEndDate(Instant.parse("2026-12-12T18:00:00Z"));
        when(requestRepository.findWithDetailsById(105L)).thenReturn(Optional.of(pastOverdue));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(105L))).thenReturn(List.of(item));
        when(requestRepository.findStatusById(105L)).thenReturn(Optional.of(RequestStatus.OVERDUE));
        when(requestRepository.findHasPendingExtensionById(105L)).thenReturn(Optional.of(false));

        assertThatThrownBy(() -> service.createExtension(
                105L, new CreateExtensionRequest("2026-12-19T18:00:00Z", "Причина"), ownerPrincipal))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void createExtensionShouldEnforceMaxBookingDaysAndCreatePendingForRegularStudent() {
        UserEntity owner = user(7L, false, true);
        AuthenticatedUserPrincipal ownerPrincipal = principal(7L, RoleCode.STUDENT, null);
        RequestEntity issued = request(104L, owner, null, RequestStatus.ISSUED);

        EquipmentModelEntity limitedModel = model(12L, "Проектор", 5);
        RequestItemEntity item = item(201L, issued, limitedModel, 1);

        when(userRepository.findById(7L)).thenReturn(Optional.of(owner));
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(issued));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(104L))).thenReturn(List.of(item));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(limitedModel));
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        when(requestRepository.findHasPendingExtensionById(104L)).thenReturn(Optional.of(false));
        when(bookingSettingRepository.findAllById(anyList())).thenReturn(List.of());

        // 7 days > model override 5 days -> 422
        assertThatThrownBy(() -> service.createExtension(
                104L, new CreateExtensionRequest("2026-12-26", "Нужно на неделю"), ownerPrincipal))
                .isInstanceOf(UnprocessableEntityException.class);

        // Date-only 2026-12-22 expands to 2026-12-22T18:00:00Z (3d9h <= 5d) -> PENDING
        RequestDetailDto result = service.createExtension(
                104L, new CreateExtensionRequest("2026-12-22", "  Не успели замеры  "), ownerPrincipal);

        assertThat(result.hasPendingExtension()).isTrue();
        assertThat(result.endDate()).isEqualTo(END_DATE);

        ArgumentCaptor<RequestExtensionEntity> extCaptor = ArgumentCaptor.forClass(RequestExtensionEntity.class);
        verify(requestExtensionRepository).saveAndFlush(extCaptor.capture());
        RequestExtensionEntity savedExt = extCaptor.getValue();
        assertThat(savedExt.getStatus()).isEqualTo(RequestExtensionStatus.PENDING);
        assertThat(savedExt.getOldEndDate()).isEqualTo(END_DATE);
        assertThat(savedExt.getNewEndDate()).isEqualTo(NEW_END_DATE);
        assertThat(savedExt.getReason()).isEqualTo("Не успели замеры");
    }

    @Test
    void createExtensionShouldAutoApproveTrustedStudentOnlyWhenNoBlockers() {
        UserEntity trustedUser = user(7L, true, true);
        AuthenticatedUserPrincipal trustedPrincipal = principal(7L, RoleCode.STUDENT, null);
        EquipmentModelEntity model = model(12L, "Проектор", null);
        EquipmentUnitEntity uniUnit = unit(31L, model, OwnerInfo.UNIVERSITY);

        RequestEntity overdueReq = request(104L, trustedUser, null, RequestStatus.OVERDUE);
        RequestItemEntity item = item(201L, overdueReq, model, 1);

        when(userRepository.findById(7L)).thenReturn(Optional.of(trustedUser));
        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(overdueReq));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(104L))).thenReturn(List.of(item));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model));
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.OVERDUE));
        when(requestRepository.findHasPendingExtensionById(104L)).thenReturn(Optional.of(false));
        when(bookingSettingRepository.findAllById(anyList())).thenReturn(List.of());
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(104L)).thenReturn(List.of(uniUnit));
        when(availabilityService.findOccupiedUnitIdsExcludingRequest(END_DATE, NEW_END_DATE, 104L))
                .thenReturn(Set.of());
        when(requestItemRepository.existsOverlappingRequestForModelsExcluding(
                List.of(12L), List.of(RequestStatus.PENDING), END_DATE, NEW_END_DATE, 104L))
                .thenReturn(false);

        RequestDetailDto autoApproved = service.createExtension(
                104L, new CreateExtensionRequest("2026-12-22", "Доп. прогон"), trustedPrincipal);

        assertThat(autoApproved.status()).isEqualTo(RequestStatus.ISSUED);
        assertThat(autoApproved.endDate()).isEqualTo(NEW_END_DATE);
        assertThat(autoApproved.hasPendingExtension()).isFalse();

        ArgumentCaptor<RequestExtensionEntity> extCaptor = ArgumentCaptor.forClass(RequestExtensionEntity.class);
        verify(requestExtensionRepository).saveAndFlush(extCaptor.capture());
        assertThat(extCaptor.getValue().getStatus()).isEqualTo(RequestExtensionStatus.APPROVED);
        assertThat(extCaptor.getValue().getReviewedAt()).isEqualTo(FIXED_NOW);
        assertThat(extCaptor.getValue().getReviewedByUserId()).isNull();

        // Fallback to PENDING on overlapping PENDING request
        RequestEntity issued2 = request(105L, trustedUser, null, RequestStatus.ISSUED);
        when(requestRepository.findWithDetailsById(105L)).thenReturn(Optional.of(issued2));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(105L))).thenReturn(List.of(item));
        when(requestRepository.findStatusById(105L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        when(requestRepository.findHasPendingExtensionById(105L)).thenReturn(Optional.of(false));
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(105L)).thenReturn(List.of(uniUnit));
        when(availabilityService.findOccupiedUnitIdsExcludingRequest(END_DATE, NEW_END_DATE, 105L))
                .thenReturn(Set.of());
        when(requestItemRepository.existsOverlappingRequestForModelsExcluding(
                List.of(12L), List.of(RequestStatus.PENDING), END_DATE, NEW_END_DATE, 105L))
                .thenReturn(true);

        RequestDetailDto pendingDueToQueue = service.createExtension(
                105L, new CreateExtensionRequest("2026-12-22", "Конфликт очереди"), trustedPrincipal);
        assertThat(pendingDueToQueue.hasPendingExtension()).isTrue();
        assertThat(pendingDueToQueue.endDate()).isEqualTo(END_DATE);

        // Fallback to PENDING on occupied unit or PERSONAL_ADMIN
        RequestEntity issued3 = request(106L, trustedUser, null, RequestStatus.ISSUED);
        when(requestRepository.findWithDetailsById(106L)).thenReturn(Optional.of(issued3));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(106L))).thenReturn(List.of(item));
        when(requestRepository.findStatusById(106L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        when(requestRepository.findHasPendingExtensionById(106L)).thenReturn(Optional.of(false));
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(106L)).thenReturn(List.of(uniUnit));
        when(availabilityService.findOccupiedUnitIdsExcludingRequest(END_DATE, NEW_END_DATE, 106L))
                .thenReturn(Set.of(31L));

        assertThat(service.createExtension(
                106L, new CreateExtensionRequest("2026-12-22", "Экземпляр занят"), trustedPrincipal)
                .hasPendingExtension()).isTrue();

        EquipmentUnitEntity personalUnit = unit(32L, model, OwnerInfo.PERSONAL_ADMIN);
        RequestEntity issued4 = request(107L, trustedUser, null, RequestStatus.ISSUED);
        when(requestRepository.findWithDetailsById(107L)).thenReturn(Optional.of(issued4));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(107L))).thenReturn(List.of(item));
        when(requestRepository.findStatusById(107L)).thenReturn(Optional.of(RequestStatus.ISSUED));
        when(requestRepository.findHasPendingExtensionById(107L)).thenReturn(Optional.of(false));
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(107L)).thenReturn(List.of(personalUnit));

        assertThat(service.createExtension(
                107L, new CreateExtensionRequest("2026-12-22", "Личная техника"), trustedPrincipal)
                .hasPendingExtension()).isTrue();
    }

    @Test
    void approveExtensionShouldEnforceRolesIdorPersonalAdminAvailabilityAndUpdateOverdue() {
        UserEntity owner = user(7L, false, true);
        AuthenticatedUserPrincipal studentPrincipal = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curatorPrincipal = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal adminPrincipal = principal(1L, RoleCode.ADMIN, null);

        EquipmentModelEntity model = model(12L, "Проектор", null);
        EquipmentUnitEntity personalUnit = unit(32L, model, OwnerInfo.PERSONAL_ADMIN);
        EquipmentUnitEntity uniUnit = unit(31L, model, OwnerInfo.UNIVERSITY);

        RequestEntity overdueReq = request(104L, owner, null, RequestStatus.OVERDUE);
        overdueReq.setHasPendingExtension(true);
        RequestItemEntity item = item(201L, overdueReq, model, 1);

        RequestExtensionEntity ext = new RequestExtensionEntity();
        ext.setId(501L);
        ext.setRequest(overdueReq);
        ext.setRequestedByUser(owner);
        ext.setOldEndDate(END_DATE);
        ext.setNewEndDate(NEW_END_DATE);
        ext.setReason("Доп. день");
        ext.setStatus(RequestExtensionStatus.PENDING);

        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(overdueReq));
        assertThatThrownBy(() -> service.approveExtension(104L, 501L, studentPrincipal))
                .isInstanceOf(ForbiddenException.class);

        when(requestExtensionRepository.findByIdAndRequestId(999L, 104L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.approveExtension(104L, 999L, curatorPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);

        when(requestExtensionRepository.findByIdAndRequestId(501L, 104L)).thenReturn(Optional.of(ext));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(104L))).thenReturn(List.of(item));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(model));
        when(requestExtensionRepository.findStatusById(501L)).thenReturn(Optional.of(RequestExtensionStatus.PENDING));
        when(requestRepository.findStatusById(104L)).thenReturn(Optional.of(RequestStatus.OVERDUE));

        // PERSONAL_ADMIN by CURATOR -> 409
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(104L)).thenReturn(List.of(personalUnit));
        assertThatThrownBy(() -> service.approveExtension(104L, 501L, curatorPrincipal))
                .isInstanceOf(ConflictException.class);

        // Occupied unit -> 409
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(104L)).thenReturn(List.of(uniUnit));
        when(availabilityService.findOccupiedUnitIdsExcludingRequest(END_DATE, NEW_END_DATE, 104L))
                .thenReturn(Set.of(31L));
        assertThatThrownBy(() -> service.approveExtension(104L, 501L, curatorPrincipal))
                .isInstanceOf(ConflictException.class);

        // Non-PENDING extension -> 409
        when(requestExtensionRepository.findStatusById(501L)).thenReturn(Optional.of(RequestExtensionStatus.REJECTED));
        assertThatThrownBy(() -> service.approveExtension(104L, 501L, curatorPrincipal))
                .isInstanceOf(ConflictException.class);
        when(requestExtensionRepository.findStatusById(501L)).thenReturn(Optional.of(RequestExtensionStatus.PENDING));

        // PERSONAL_ADMIN by ADMIN with free unit -> 200 ISSUED + notification
        when(requestItemUnitRepository.findAssignedUnitsByRequestId(104L)).thenReturn(List.of(personalUnit));
        when(availabilityService.findOccupiedUnitIdsExcludingRequest(END_DATE, NEW_END_DATE, 104L))
                .thenReturn(Set.of());

        RequestDetailDto approved = service.approveExtension(104L, 501L, adminPrincipal);
        assertThat(approved.status()).isEqualTo(RequestStatus.ISSUED);
        assertThat(approved.endDate()).isEqualTo(NEW_END_DATE);
        assertThat(approved.hasPendingExtension()).isFalse();
        assertThat(ext.getStatus()).isEqualTo(RequestExtensionStatus.APPROVED);
        assertThat(ext.getReviewedByUserId()).isEqualTo(1L);
        assertThat(ext.getReviewedAt()).isEqualTo(FIXED_NOW);
        verify(notificationDispatchService).dispatchExtensionDecisionNotification(overdueReq, ext);
    }

    @Test
    void rejectExtensionShouldValidateReasonStatusIdorAndPreserveOldEndDate() {
        UserEntity owner = user(7L, false, true);
        AuthenticatedUserPrincipal studentPrincipal = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curatorPrincipal = principal(8L, RoleCode.CURATOR, null);

        RequestEntity overdueReq = request(104L, owner, null, RequestStatus.OVERDUE);
        overdueReq.setHasPendingExtension(true);

        RequestExtensionEntity ext = new RequestExtensionEntity();
        ext.setId(502L);
        ext.setRequest(overdueReq);
        ext.setRequestedByUser(owner);
        ext.setOldEndDate(END_DATE);
        ext.setNewEndDate(NEW_END_DATE);
        ext.setReason("Доп. день");
        ext.setStatus(RequestExtensionStatus.PENDING);

        assertThatThrownBy(() -> service.rejectExtension(
                104L, 502L, new RejectRequestRequest("   "), curatorPrincipal))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(notificationDispatchService);

        when(requestRepository.findWithDetailsById(104L)).thenReturn(Optional.of(overdueReq));
        assertThatThrownBy(() -> service.rejectExtension(
                104L, 502L, new RejectRequestRequest("Занято"), studentPrincipal))
                .isInstanceOf(ForbiddenException.class);

        when(requestExtensionRepository.findByIdAndRequestId(999L, 104L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.rejectExtension(
                104L, 999L, new RejectRequestRequest("Занято"), curatorPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);

        when(requestExtensionRepository.findByIdAndRequestId(502L, 104L)).thenReturn(Optional.of(ext));
        when(requestExtensionRepository.findStatusById(502L)).thenReturn(Optional.of(RequestExtensionStatus.APPROVED));
        assertThatThrownBy(() -> service.rejectExtension(
                104L, 502L, new RejectRequestRequest("Занято"), curatorPrincipal))
                .isInstanceOf(ConflictException.class);

        when(requestExtensionRepository.findStatusById(502L)).thenReturn(Optional.of(RequestExtensionStatus.PENDING));
        RequestDetailDto rejected = service.rejectExtension(
                104L, 502L, new RejectRequestRequest("  Нужно другому студенту  "), curatorPrincipal);

        assertThat(rejected.status()).isEqualTo(RequestStatus.OVERDUE);
        assertThat(rejected.endDate()).isEqualTo(END_DATE);
        assertThat(rejected.hasPendingExtension()).isFalse();
        assertThat(ext.getStatus()).isEqualTo(RequestExtensionStatus.REJECTED);
        assertThat(ext.getRejectionReason()).isEqualTo("Нужно другому студенту");
        assertThat(ext.getReviewedByUserId()).isEqualTo(8L);
        assertThat(ext.getReviewedAt()).isEqualTo(FIXED_NOW);
        verify(notificationDispatchService).dispatchExtensionDecisionNotification(overdueReq, ext);
    }

    private static UserEntity user(Long id, boolean trusted, boolean active) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setEmail("user" + id + "@handoff.local");
        u.setFullName("User " + id);
        u.setTrusted(trusted);
        u.setActive(active);
        return u;
    }

    private static EventEntity event(Long id) {
        EventEntity e = new EventEntity();
        e.setId(id);
        e.setTitle("Event " + id);
        return e;
    }

    private static RequestEntity request(Long id, UserEntity owner, EventEntity event, RequestStatus status) {
        RequestEntity r = new RequestEntity();
        r.setId(id);
        r.setUser(owner);
        r.setEvent(event);
        r.setPurpose("Цель");
        r.setUsageLocation("D412");
        r.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        r.setStartDate(START_DATE);
        r.setEndDate(END_DATE);
        r.setStatus(status);
        r.setCreatedAt(START_DATE.minusSeconds(3600));
        return r;
    }

    private static EquipmentModelEntity model(Long id, String name, Integer maxDaysOverride) {
        EquipmentModelEntity m = new EquipmentModelEntity();
        m.setId(id);
        m.setName(name);
        m.setMaxBookingDaysOverride(maxDaysOverride);
        return m;
    }

    private static RequestItemEntity item(Long id, RequestEntity request, EquipmentModelEntity model, int qty) {
        RequestItemEntity ri = new RequestItemEntity();
        ri.setId(id);
        ri.setRequest(request);
        ri.setModel(model);
        ri.setQuantity(qty);
        return ri;
    }

    private static EquipmentUnitEntity unit(Long id, EquipmentModelEntity model, OwnerInfo ownerInfo) {
        StorageLocationEntity sl = new StorageLocationEntity();
        sl.setId(1L);
        sl.setLocationType(StorageLocationType.AUDITORIUM);
        sl.setRoom("D734");
        EquipmentUnitEntity u = new EquipmentUnitEntity();
        u.setId(id);
        u.setModel(model);
        u.setOwnerInfo(ownerInfo);
        u.setConditionStatus(ConditionStatus.WORKING);
        u.setStorageLocation(sl);
        return u;
    }

    private static BookingSettingEntity setting(String key, String value, SettingValueType type) {
        BookingSettingEntity s = new BookingSettingEntity();
        s.setSettingKey(key);
        s.setSettingValue(value);
        s.setValueType(type);
        return s;
    }

    private static AuthenticatedUserPrincipal principal(Long id, RoleCode roleCode, Long eventId) {
        return new AuthenticatedUserPrincipal(
                id,
                "user" + id + "@handoff.local",
                "User " + id,
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, eventId, FIXED_NOW.minusSeconds(3600), null))
        );
    }
}
