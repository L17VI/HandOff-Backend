package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.CreateRequestItemRequest;
import ru.handoff.dto.CreateRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.SettingValueType;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.exception.UnprocessableEntityException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.ModelAllowedTaskTypePair;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.ReturnIssueRepository;
import ru.handoff.repository.TaskTypeRepository;
import ru.handoff.repository.UserRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequestServiceTest {

    // Fixed clock: 2026-12-15T10:00:00Z
    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Mock
    private UserRepository userRepository;
    @Mock
    private EventRepository eventRepository;
    @Mock
    private TaskTypeRepository taskTypeRepository;
    @Mock
    private EquipmentModelRepository equipmentModelRepository;
    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;
    @Mock
    private BookingSettingRepository bookingSettingRepository;
    @Mock
    private RequestRepository requestRepository;
    @Mock
    private RequestItemRepository requestItemRepository;
    @Mock
    private RequestItemUnitRepository requestItemUnitRepository;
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

    private RequestService service;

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
        service = new RequestService(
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
                assembler,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        lenient().when(bookingSettingRepository.findAllById(anyIterable())).thenReturn(defaultSettings());
        lenient().when(equipmentModelRepository.findAllowedTaskTypePairsByModelIds(anyCollection()))
                .thenReturn(List.of());
    }

    @Test
    void shouldRejectNullUserMissingUserAndInactiveUser() {
        CreateRequestRequest req = validRequest(null, null, "2026-12-20", "2026-12-20");

        assertThatThrownBy(() -> service.createRequest(req, null))
                .isInstanceOf(UnauthorizedException.class);

        when(userRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createRequest(req, 99L))
                .isInstanceOf(UnauthorizedException.class);

        UserEntity inactive = user(7L, false, false);
        when(userRepository.findById(7L)).thenReturn(Optional.of(inactive));
        assertThatThrownBy(() -> service.createRequest(req, 7L))
                .isInstanceOf(ForbiddenException.class);

        verifyNoInteractions(equipmentModelRepository, requestRepository, notificationDispatchService);
    }

    @Test
    void shouldRejectInvalidInputsWith400AndMissingReferencesWith404() {
        UserEntity student = user(7L, false, true);
        when(userRepository.findById(7L)).thenReturn(Optional.of(student));

        // Blank purpose / usageLocation / duplicate modelId / endDate <= startDate / date-only end <= timestamp start
        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(null, null, "   ", "D412", null, null, "2026-12-20", "2026-12-20",
                        List.of(new CreateRequestItemRequest(1L, 1))),
                7L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(null, null, "Защита", " ", null, null, "2026-12-20", "2026-12-20",
                        List.of(new CreateRequestItemRequest(1L, 1))),
                7L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(null, null, "Защита", "D412", null, null, "2026-12-20", "2026-12-20",
                        List.of()),
                7L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(null, null, "Защита", "D412", null, null, "2026-12-20", "2026-12-20",
                        List.of(new CreateRequestItemRequest(10L, 1), new CreateRequestItemRequest(10L, 2))),
                7L)).isInstanceOf(BadRequestException.class);

        // 2026-12-20 -> 18:00:00Z, so start=18:00:00Z and end="2026-12-20" -> endDate == startDate -> 400
        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(null, null, "Защита", "D412", null, null,
                        "2026-12-20T18:00:00Z", "2026-12-20",
                        List.of(new CreateRequestItemRequest(10L, 1))),
                7L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(0L, null, "Защита", "D412", null, null, "2026-12-20", "2026-12-20",
                        List.of(new CreateRequestItemRequest(10L, 1))),
                7L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createRequest(
                new CreateRequestRequest(null, -1L, "Защита", "D412", null, null, "2026-12-20", "2026-12-20",
                        List.of(new CreateRequestItemRequest(10L, 1))),
                7L)).isInstanceOf(BadRequestException.class);

        // 404: missing event
        when(eventRepository.findById(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createRequest(
                validRequest(404L, null, "2026-12-20", "2026-12-20"), 7L))
                .isInstanceOf(ResourceNotFoundException.class);

        // 404: missing task type
        when(taskTypeRepository.findById(505L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, 505L, "2026-12-20", "2026-12-20"), 7L))
                .isInstanceOf(ResourceNotFoundException.class);

        // 404: missing model
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, null, "2026-12-20", "2026-12-20"), 7L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void businessStep3ShouldRejectBlockedModelExternalUnitsAndInsufficientTotalEligibleUnits() {
        UserEntity student = user(7L, false, true);
        when(userRepository.findById(7L)).thenReturn(Optional.of(student));

        EquipmentModelEntity blocked = model(12L, "Blocked", true, null, null);
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(blocked));

        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, null, "2026-12-20", "2026-12-20"), 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // Only EXTERNAL / EXTERNAL_VENUE working units -> 422
        EquipmentModelEntity externalOnly = model(12L, "Cube", false, null, null);
        StorageLocationEntity extLoc = location(1L, StorageLocationType.EXTERNAL_VENUE, "Артэтаж", "Сектор", "Ящик");
        StorageLocationEntity audLoc = location(2L, StorageLocationType.AUDITORIUM, "D734", "Стеллаж A", "Коробка 1");
        EquipmentUnitEntity extUnit = unit(101L, externalOnly, OwnerInfo.EXTERNAL, extLoc, false);
        EquipmentUnitEntity venueUnit = unit(102L, externalOnly, OwnerInfo.UNIVERSITY, extLoc, false);

        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(externalOnly));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(extUnit, venueUnit));

        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, null, "2026-12-20", "2026-12-20"), 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // 1 eligible unit + 1 EXTERNAL unit, requesting quantity 2 -> 422
        EquipmentUnitEntity uniUnit = unit(103L, externalOnly, OwnerInfo.UNIVERSITY, audLoc, false);
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(extUnit, uniUnit));

        CreateRequestRequest qty2 = new CreateRequestRequest(
                null, null, "Выставка", "D412", "Корпус D", UsageLocationType.UNIVERSITY_BUILDING,
                "2026-12-20", "2026-12-20", List.of(new CreateRequestItemRequest(12L, 2)));
        assertThatThrownBy(() -> service.createRequest(qty2, 7L))
                .isInstanceOf(UnprocessableEntityException.class);
    }

    @Test
    void businessStep4AndStep5ShouldEnforceMaxBookingDaysAndAllowedTaskTypes() {
        UserEntity student = user(7L, false, true);
        when(userRepository.findById(7L)).thenReturn(Optional.of(student));

        EquipmentModelEntity limited = model(12L, "Mac mini", false, 3, 0);
        StorageLocationEntity audLoc = location(1L, StorageLocationType.AUDITORIUM, "D734", "Стеллаж A", "Коробка 1");
        EquipmentUnitEntity uniUnit = unit(101L, limited, OwnerInfo.UNIVERSITY, audLoc, false);

        TaskTypeEntity exhibition = taskType(1L, "EXHIBITION", "Выставка");
        TaskTypeEntity defense = taskType(2L, "DEFENSE", "Защита");
        lenient().when(taskTypeRepository.findById(1L)).thenReturn(Optional.of(exhibition));
        lenient().when(taskTypeRepository.findById(2L)).thenReturn(Optional.of(defense));

        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(limited));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(uniUnit));
        when(equipmentModelRepository.findAllowedTaskTypePairsByModelIds(List.of(12L)))
                .thenReturn(List.of(new ModelAllowedTaskTypePair(12L, 1L)));

        // > 3 days (4 days) -> 422
        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, 1L, "2026-12-20T09:00:00Z", "2026-12-24T09:00:01Z"), 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // Allowed taskTypes restricted to [1], passing null -> 422
        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, null, "2026-12-20T09:00:00Z", "2026-12-21T09:00:00Z"), 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // Passing taskTypeId=2 -> 422
        assertThatThrownBy(() -> service.createRequest(
                validRequest(null, 2L, "2026-12-20T09:00:00Z", "2026-12-21T09:00:00Z"), 7L))
                .isInstanceOf(UnprocessableEntityException.class);
    }

    @Test
    void businessStep6ShouldComputeMaxAdvanceHoursAcrossModelAdminHomeUniversityPassAndPastDates() {
        UserEntity student = user(7L, false, true);
        when(userRepository.findById(7L)).thenReturn(Optional.of(student));

        EquipmentModelEntity cable = model(10L, "HDMI", false, null, 0);
        EquipmentModelEntity projector = model(20L, "Projector", false, null, 12);

        StorageLocationEntity audLoc = location(1L, StorageLocationType.AUDITORIUM, "D734", "Сектор A", "Коробка 1");
        StorageLocationEntity homeLoc = location(2L, StorageLocationType.ADMIN_HOME, "Дом", null, "Коробка 2");

        EquipmentUnitEntity cableUnit = unit(101L, cable, OwnerInfo.UNIVERSITY, audLoc, true);
        EquipmentUnitEntity projAudUnit = unit(201L, projector, OwnerInfo.UNIVERSITY, audLoc, false);
        EquipmentUnitEntity projHomeUnit = unit(202L, projector, OwnerInfo.PERSONAL_ADMIN, homeLoc, false);

        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(10L, 20L)))
                .thenReturn(List.of(cable, projector));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(10L, 20L)))
                .thenReturn(List.of(cableUnit, projAudUnit, projHomeUnit));

        // 1) Past startDate with 0h model -> 422
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(10L))).thenReturn(List.of(cable));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(10L)))
                .thenReturn(List.of(cableUnit));
        CreateRequestRequest pastReq = new CreateRequestRequest(
                null, null, "Тест", "D401", "Корпус D", UsageLocationType.UNIVERSITY_BUILDING,
                FIXED_NOW.minusSeconds(1).toString(), FIXED_NOW.plus(2, ChronoUnit.HOURS).toString(),
                List.of(new CreateRequestItemRequest(10L, 1)));
        assertThatThrownBy(() -> service.createRequest(pastReq, 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // 2) University pass rule: usageLocationType=EXTERNAL_VENUE + requiresUniversityPass=true -> 120h (5 days)
        Instant tooSoonForPass = FIXED_NOW.plus(119, ChronoUnit.HOURS);
        CreateRequestRequest passTooSoon = new CreateRequestRequest(
                null, null, "Выставка", "Артэтаж", null, UsageLocationType.EXTERNAL_VENUE,
                tooSoonForPass.toString(), tooSoonForPass.plus(4, ChronoUnit.HOURS).toString(),
                List.of(new CreateRequestItemRequest(10L, 1)));
        assertThatThrownBy(() -> service.createRequest(passTooSoon, 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // 3) Admin home rule across multi-item kit:
        //    projector qty=1 uses projAudUnit (nonAdminHomeCount=1 >= 1 -> 12h),
        //    projector qty=2 forces projHomeUnit (nonAdminHomeCount=1 < 2 -> max(12h, 24h) = 24h!)
        Instant startAt18Hours = FIXED_NOW.plus(18, ChronoUnit.HOURS);
        CreateRequestRequest kitRequiringAdminHome = new CreateRequestRequest(
                null, null, "Тест комплекта", "D412", "Корпус D", UsageLocationType.UNIVERSITY_BUILDING,
                startAt18Hours.toString(), startAt18Hours.plus(4, ChronoUnit.HOURS).toString(),
                List.of(
                        new CreateRequestItemRequest(20L, 2),
                        new CreateRequestItemRequest(10L, 1)
                ));
        assertThatThrownBy(() -> service.createRequest(kitRequiringAdminHome, 7L))
                .isInstanceOf(UnprocessableEntityException.class);

        // Verify lock order was sorted ascending [10L, 20L] even though request had [20L, 10L]
        verify(equipmentModelRepository).lockAllByIdInOrderByIdAsc(List.of(10L, 20L));

        // Exactly 24h advance passes! (12h + admin_home 24h, inside UNIVERSITY_BUILDING so no 120h pass rule)
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(20L))).thenReturn(List.of(projector));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(20L)))
                .thenReturn(List.of(projAudUnit, projHomeUnit));
        Instant exact24h = FIXED_NOW.plus(24, ChronoUnit.HOURS);
        CreateRequestRequest exactBoundaryKit = new CreateRequestRequest(
                null, null, "Тест границы", "D412", "Корпус D", UsageLocationType.UNIVERSITY_BUILDING,
                exact24h.toString(), exact24h.plus(4, ChronoUnit.HOURS).toString(),
                List.of(new CreateRequestItemRequest(20L, 2)));
        stubSuccessfulSave();

        RequestDetailDto created = service.createRequest(exactBoundaryKit, 7L);
        assertThat(created.status()).isEqualTo(RequestStatus.PENDING);
        assertThat(created.requiresOwnerApproval()).isTrue();
    }

    @Test
    void trustedStudentShouldAutoApprovePrioritizingAuditoriumOverAdminHomeAndSortedById() {
        UserEntity trusted = user(8L, true, true);
        when(userRepository.findById(8L)).thenReturn(Optional.of(trusted));

        EquipmentModelEntity cable = model(12L, "HDMI 15м", false, null, 0);
        StorageLocationEntity homeLoc = location(1L, StorageLocationType.ADMIN_HOME, "Дом", null, "Коробка-Дом");
        StorageLocationEntity audLoc = location(2L, StorageLocationType.AUDITORIUM, "D734", "Стеллаж B", "Коробка №4");

        // unit 50 in ADMIN_HOME (UNIVERSITY owned), unit 60 & 70 in AUDITORIUM (UNIVERSITY owned), unit 40 PERSONAL_ADMIN
        EquipmentUnitEntity personalUnit = unit(40L, cable, OwnerInfo.PERSONAL_ADMIN, audLoc, false);
        EquipmentUnitEntity homeUniUnit = unit(50L, cable, OwnerInfo.UNIVERSITY, homeLoc, false);
        EquipmentUnitEntity audUniUnit1 = unit(60L, cable, OwnerInfo.UNIVERSITY, audLoc, false);
        EquipmentUnitEntity audUniUnit2 = unit(70L, cable, OwnerInfo.UNIVERSITY, audLoc, false);

        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(cable));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(personalUnit, homeUniUnit, audUniUnit2, audUniUnit1));

        stubSuccessfulSave();

        // usageLocationType=null -> OTHER -> universityPass rule applies (5 days = 120h; Dec 21 - Dec 15 10:00 >= 120h)
        // Also verifies date-only expansion to 09:00:00Z / 18:00:00Z.
        CreateRequestRequest validDateOnlyReq = new CreateRequestRequest(
                null, null, "  Защита  ", "  Ауд D412  ", "  Корпус D  ", null,
                "2026-12-21", "2026-12-21",
                List.of(new CreateRequestItemRequest(12L, 2)));
        Instant dec21Start = Instant.parse("2026-12-21T09:00:00Z");
        Instant dec21End = Instant.parse("2026-12-21T18:00:00Z");
        when(availabilityService.findOccupiedUnitIds(dec21Start, dec21End)).thenReturn(Set.of());
        when(requestItemRepository.existsOverlappingRequestForModels(
                List.of(12L), List.of(RequestStatus.PENDING), dec21Start, dec21End))
                .thenReturn(false);

        RequestDetailDto result = service.createRequest(validDateOnlyReq, 8L);

        assertThat(result.status()).isEqualTo(RequestStatus.APPROVED);
        assertThat(result.usageLocationType()).isEqualTo(UsageLocationType.OTHER);
        assertThat(result.startDate()).isEqualTo(dec21Start);
        assertThat(result.endDate()).isEqualTo(dec21End);
        assertThat(result.reviewedByUserId()).isNull();
        assertThat(result.reviewedAt()).isNull();
        assertThat(result.inQueue()).isFalse();
        assertThat(result.requiresOwnerApproval()).isFalse();
        assertThat(result.isReturnVerified()).isFalse();
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().assignedUnits())
                .extracting(u -> u.unitId())
                .containsExactly(60L, 70L);
        assertThat(result.items().getFirst().assignedUnits().getFirst().storageLocation().boxNumber())
                .isEqualTo("Коробка №4");

        verifyNoInteractions(notificationDispatchService);
        verify(requestItemUnitRepository).saveAllAndFlush(anyList());
    }

    @Test
    void trustedStudentShouldFallbackToPendingOnPendingConflictOrOnlyPersonalAdminFree() {
        UserEntity trusted = user(8L, true, true);
        when(userRepository.findById(8L)).thenReturn(Optional.of(trusted));

        EquipmentModelEntity projector = model(12L, "Epson", false, null, 0);
        StorageLocationEntity audLoc = location(1L, StorageLocationType.AUDITORIUM, "D734", "Сектор A", "Коробка 1");
        EquipmentUnitEntity uniUnit = unit(101L, projector, OwnerInfo.UNIVERSITY, audLoc, false);
        EquipmentUnitEntity adminUnit = unit(102L, projector, OwnerInfo.PERSONAL_ADMIN, audLoc, false);

        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(projector));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(uniUnit, adminUnit));

        Instant start = Instant.parse("2026-12-21T09:00:00Z");
        Instant end = Instant.parse("2026-12-21T18:00:00Z");

        // Case 1: Overlapping PENDING exists -> fallback to PENDING with inQueue=true and empty assignedUnits
        when(availabilityService.findOccupiedUnitIds(start, end)).thenReturn(Set.of());
        when(requestItemRepository.existsOverlappingRequestForModels(
                List.of(12L), List.of(RequestStatus.PENDING), start, end))
                .thenReturn(true);
        stubSuccessfulSave();

        RequestDetailDto conflictPendingDto = service.createRequest(
                validRequest(null, null, "2026-12-21", "2026-12-21"), 8L);
        assertThat(conflictPendingDto.status()).isEqualTo(RequestStatus.PENDING);
        assertThat(conflictPendingDto.inQueue()).isTrue();
        assertThat(conflictPendingDto.requiresOwnerApproval()).isTrue();
        assertThat(conflictPendingDto.items().getFirst().assignedUnits()).isEmpty();
        verify(notificationDispatchService).dispatchNewRequestNotifications(any(RequestEntity.class));
        verify(requestItemUnitRepository, never()).saveAllAndFlush(anyList());

        // Case 2: No PENDING conflict, but uniUnit is occupied so only PERSONAL_ADMIN is free -> fallback to PENDING
        when(requestItemRepository.existsOverlappingRequestForModels(
                List.of(12L), List.of(RequestStatus.PENDING), start, end))
                .thenReturn(false);
        when(availabilityService.findOccupiedUnitIds(start, end)).thenReturn(Set.of(101L));
        when(requestItemRepository.existsOverlappingRequestForModels(
                List.of(12L), RequestDetailAssembler.ACTIVE_QUEUE_STATUSES, start, end))
                .thenReturn(true);

        RequestDetailDto personalAdminFallbackDto = service.createRequest(
                validRequest(null, null, "2026-12-21", "2026-12-21"), 8L);
        assertThat(personalAdminFallbackDto.status()).isEqualTo(RequestStatus.PENDING);
        assertThat(personalAdminFallbackDto.inQueue()).isTrue();
        assertThat(personalAdminFallbackDto.requiresOwnerApproval()).isTrue();
        assertThat(personalAdminFallbackDto.items().getFirst().assignedUnits()).isEmpty();
    }

    @Test
    void regularStudentShouldCreatePendingRequestWithEventAndTaskTypeAndDispatchNotifications() {
        UserEntity student = user(7L, false, true);
        EventEntity event = new EventEntity();
        event.setId(3L);
        event.setTitle("Выставка");
        event.setEventType(EventType.INTERNAL);
        TaskTypeEntity taskType = taskType(2L, "DEFENSE", "Защита");

        EquipmentModelEntity projector = model(12L, "Epson", false, null, 0);
        StorageLocationEntity audLoc = location(1L, StorageLocationType.AUDITORIUM, "D734", "Сектор A", "Коробка 1");
        EquipmentUnitEntity uniUnit = unit(101L, projector, OwnerInfo.UNIVERSITY, audLoc, false);

        when(userRepository.findById(7L)).thenReturn(Optional.of(student));
        when(eventRepository.findById(3L)).thenReturn(Optional.of(event));
        when(taskTypeRepository.findById(2L)).thenReturn(Optional.of(taskType));
        when(equipmentModelRepository.lockAllByIdInOrderByIdAsc(List.of(12L))).thenReturn(List.of(projector));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(12L)))
                .thenReturn(List.of(uniUnit));

        Instant start = Instant.parse("2026-12-21T09:00:00Z");
        Instant end = Instant.parse("2026-12-21T18:00:00Z");
        when(availabilityService.findOccupiedUnitIds(start, end)).thenReturn(Set.of());
        when(requestItemRepository.existsOverlappingRequestForModels(
                List.of(12L), RequestDetailAssembler.ACTIVE_QUEUE_STATUSES, start, end))
                .thenReturn(false);

        stubSuccessfulSave();

        RequestDetailDto dto = service.createRequest(
                validRequest(3L, 2L, "2026-12-21", "2026-12-21"), 7L);

        assertThat(dto.status()).isEqualTo(RequestStatus.PENDING);
        assertThat(dto.inQueue()).isFalse();
        assertThat(dto.requiresOwnerApproval()).isFalse();
        assertThat(dto.event().id()).isEqualTo(3L);
        assertThat(dto.taskType().id()).isEqualTo(2L);
        assertThat(dto.items().getFirst().assignedUnits()).isEmpty();

        ArgumentCaptor<RequestEntity> savedReqCaptor = ArgumentCaptor.forClass(RequestEntity.class);
        verify(notificationDispatchService).dispatchNewRequestNotifications(savedReqCaptor.capture());
        assertThat(savedReqCaptor.getValue().getStatus()).isEqualTo(RequestStatus.PENDING);
        verify(requestItemUnitRepository, never()).saveAllAndFlush(anyList());
    }

    private void stubSuccessfulSave() {
        when(requestRepository.saveAndFlush(any(RequestEntity.class))).thenAnswer(invocation -> {
            RequestEntity entity = invocation.getArgument(0);
            entity.setId(500L);
            return entity;
        });
        when(requestItemRepository.saveAllAndFlush(anyList())).thenAnswer(invocation -> {
            List<RequestItemEntity> items = invocation.getArgument(0);
            long id = 600L;
            for (RequestItemEntity item : items) {
                item.setId(id++);
            }
            return items;
        });
        lenient().when(requestItemUnitRepository.saveAllAndFlush(anyList())).thenAnswer(invocation -> {
            List<RequestItemUnitEntity> links = invocation.getArgument(0);
            long id = 700L;
            for (RequestItemUnitEntity link : links) {
                link.setId(id++);
            }
            return links;
        });
    }

    private static CreateRequestRequest validRequest(
            Long eventId,
            Long taskTypeId,
            String startDate,
            String endDate
    ) {
        return new CreateRequestRequest(
                eventId,
                taskTypeId,
                "Защита проекта",
                "Аудитория D412",
                "Корпус D",
                UsageLocationType.UNIVERSITY_BUILDING,
                startDate,
                endDate,
                List.of(new CreateRequestItemRequest(12L, 1))
        );
    }

    private static UserEntity user(Long id, boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setFullName("Тестовый Пользователь");
        user.setEmail("user" + id + "@handoff.local");
        user.setTrusted(trusted);
        user.setActive(active);
        return user;
    }

    private static EquipmentModelEntity model(
            Long id,
            String name,
            boolean blocked,
            Integer maxDaysOverride,
            Integer minHoursOverride
    ) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setId(id);
        model.setName(name);
        model.setBookingBlocked(blocked);
        model.setMaxBookingDaysOverride(maxDaysOverride);
        model.setMinAdvanceHoursOverride(minHoursOverride);
        return model;
    }

    private static StorageLocationEntity location(
            Long id,
            StorageLocationType type,
            String room,
            String sector,
            String boxNumber
    ) {
        StorageLocationEntity location = new StorageLocationEntity();
        location.setId(id);
        location.setLocationType(type);
        location.setBuilding(type == StorageLocationType.AUDITORIUM ? "Корпус D" : null);
        location.setRoom(room);
        location.setSector(sector);
        location.setBoxNumber(boxNumber);
        return location;
    }

    private static EquipmentUnitEntity unit(
            Long id,
            EquipmentModelEntity model,
            OwnerInfo ownerInfo,
            StorageLocationEntity location,
            boolean requiresPass
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setId(id);
        unit.setModel(model);
        unit.setInventoryNumber("INV-" + id);
        unit.setOwnerInfo(ownerInfo);
        unit.setStorageLocation(location);
        unit.setRequiresUniversityPass(requiresPass);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setBookingBlocked(false);
        return unit;
    }

    private static TaskTypeEntity taskType(Long id, String code, String name) {
        TaskTypeEntity tt = new TaskTypeEntity();
        tt.setId(id);
        tt.setCode(code);
        tt.setName(name);
        return tt;
    }

    private static List<BookingSettingEntity> defaultSettings() {
        return List.of(
                intSetting("default_max_booking_days", "14"),
                intSetting("default_min_advance_hours", "0"),
                intSetting("admin_home_min_advance_hours", "24"),
                intSetting("university_pass_max_days", "5")
        );
    }

    private static BookingSettingEntity intSetting(String key, String value) {
        BookingSettingEntity setting = new BookingSettingEntity();
        setting.setSettingKey(key);
        setting.setSettingValue(value);
        setting.setValueType(SettingValueType.INT);
        return setting;
    }
}
