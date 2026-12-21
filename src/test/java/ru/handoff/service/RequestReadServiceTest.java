package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.RequestStatusHistoryDto;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RequestStatusHistoryEntity;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.SettingValueType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.ReturnIssueRepository;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.AuthenticatedUserPrincipal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequestReadServiceTest {

    @Mock
    private RequestRepository requestRepository;
    @Mock
    private BookingSettingRepository bookingSettingRepository;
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
    private EquipmentUnitRepository equipmentUnitRepository;
    @Mock
    private EquipmentUnitAvailabilityService availabilityService;

    private RequestReadService service;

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
        service = new RequestReadService(
                requestRepository, requestStatusHistoryRepository, bookingSettingRepository, assembler);
    }

    @Test
    void shouldEnforceAuthRoleVisibilityAndFilterValidation() {
        assertThatThrownBy(() -> service.getRequests(null, null, null, null, null, null, null, null, null, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.getRequestById(1L, null))
                .isInstanceOf(UnauthorizedException.class);

        AuthenticatedUserPrincipal noRoles = new AuthenticatedUserPrincipal(
                10L, "norole@handoff.local", "No Role", false, true, List.of());
        assertThatThrownBy(() -> service.getRequests(null, null, null, null, null, null, null, null, null, noRoles))
                .isInstanceOf(ForbiddenException.class);

        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        assertThatThrownBy(() -> service.getRequests(false, null, null, null, null, null, null, null, null, student))
                .isInstanceOf(ForbiddenException.class);

        // Invalid numeric IDs and inverted date range -> 400
        assertThatThrownBy(() -> service.getRequests(true, null, 0L, null, null, null, null, null, null, student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRequests(true, null, null, -1L, null, null, null, null, null, student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRequests(true, null, null, null, null, null, 0L, null, null, student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRequests(
                true, null, null, null, null, null, null, "2026-12-22", "2026-12-20", student))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRequestById(0L, student))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(requestRepository, bookingSettingRepository);
    }

    @Test
    void pendingQueueShouldSortByTaskTypePriorityOrderCreatedAtAscAndNullOrUnknownLast() {
        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        UserEntity student = user(7L, "Студент");

        TaskTypeEntity exhibition = taskType(1L, "EXHIBITION", "Выставка");
        TaskTypeEntity defense = taskType(2L, "DEFENSE", "Защита");
        TaskTypeEntity testTask = taskType(3L, "TEST", "Тестирование");
        TaskTypeEntity unknownTask = taskType(4L, "OTHER_TASK", "Прочее");

        RequestEntity rNullTask = pendingReq(10L, student, null, Instant.parse("2026-12-10T08:00:00Z"));
        RequestEntity rUnknown = pendingReq(11L, student, unknownTask, Instant.parse("2026-12-10T07:00:00Z"));
        RequestEntity rTest = pendingReq(12L, student, testTask, Instant.parse("2026-12-10T09:00:00Z"));
        RequestEntity rDefenseLater = pendingReq(13L, student, defense, Instant.parse("2026-12-10T11:00:00Z"));
        RequestEntity rDefenseEarlier = pendingReq(14L, student, defense, Instant.parse("2026-12-10T10:00:00Z"));
        RequestEntity rExhibition = pendingReq(15L, student, exhibition, Instant.parse("2026-12-10T12:00:00Z"));

        when(requestRepository.findAll(
                ArgumentMatchers.<Specification<RequestEntity>>any(), any(Sort.class)))
                .thenReturn(List.of(rNullTask, rUnknown, rTest, rDefenseLater, rDefenseEarlier, rExhibition));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        when(requestExtensionRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        when(returnIssueRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        when(availabilityService.findOccupiedUnitIds(any(), any())).thenReturn(Set.of());

        // 1. Missing setting -> fallback EXHIBITION,DEFENSE,TEST
        when(bookingSettingRepository.findById("task_type_priority_order")).thenReturn(Optional.empty());
        List<RequestDetailDto> defaultSorted = service.getRequests(
                null, RequestStatus.PENDING, null, null, null, null, null, null, null, curator);
        assertThat(defaultSorted).extracting(RequestDetailDto::id)
                .containsExactly(15L, 14L, 13L, 12L, 11L, 10L);

        // 2. Custom setting TEST,EXHIBITION -> TEST first, EXHIBITION second, DEFENSE/OTHER/null last ordered by createdAt ASC
        BookingSettingEntity customSetting = new BookingSettingEntity();
        customSetting.setSettingKey("task_type_priority_order");
        customSetting.setSettingValue("TEST, EXHIBITION");
        customSetting.setValueType(SettingValueType.STRING);
        when(bookingSettingRepository.findById("task_type_priority_order")).thenReturn(Optional.of(customSetting));

        List<RequestDetailDto> customSorted = service.getRequests(
                null, RequestStatus.PENDING, null, null, null, null, null, null, null, curator);
        assertThat(customSorted).extracting(RequestDetailDto::id)
                .containsExactly(12L, 15L, 11L, 10L, 14L, 13L);
    }

    @Test
    void getRequestByIdShouldEnforce404AndStrictIdorRules() {
        UserEntity owner = user(7L, "Владелец");
        EventEntity event3 = new EventEntity();
        event3.setId(3L);
        event3.setTitle("Событие 3");

        RequestEntity eventReq = pendingReq(100L, owner, null, Instant.parse("2026-12-10T10:00:00Z"));
        eventReq.setEvent(event3);
        RequestEntity noEventReq = pendingReq(101L, owner, null, Instant.parse("2026-12-10T10:00:00Z"));

        when(requestRepository.findWithDetailsById(999L)).thenReturn(Optional.empty());
        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(eventReq));
        when(requestRepository.findWithDetailsById(101L)).thenReturn(Optional.of(noEventReq));
        when(requestItemRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        when(requestExtensionRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        when(returnIssueRepository.findByRequestIdInOrderByIdAsc(anyCollection())).thenReturn(List.of());
        when(availabilityService.findOccupiedUnitIds(any(), any())).thenReturn(Set.of());

        AuthenticatedUserPrincipal otherStudent = principal(8L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal otherEventCurator = principal(9L, RoleCode.EVENT_CURATOR, 99L);
        AuthenticatedUserPrincipal assignedEventCurator = principal(10L, RoleCode.EVENT_CURATOR, 3L);
        AuthenticatedUserPrincipal curator = principal(2L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);

        assertThatThrownBy(() -> service.getRequestById(999L, admin))
                .isInstanceOf(ResourceNotFoundException.class);

        // Forbidden cases
        assertThatThrownBy(() -> service.getRequestById(100L, otherStudent))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.getRequestById(100L, otherEventCurator))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.getRequestById(101L, assignedEventCurator))
                .isInstanceOf(ForbiddenException.class);

        // Allowed cases
        assertThat(service.getRequestById(100L, principal(7L, RoleCode.STUDENT, null)).id()).isEqualTo(100L);
        assertThat(service.getRequestById(100L, assignedEventCurator).id()).isEqualTo(100L);
        assertThat(service.getRequestById(100L, curator).id()).isEqualTo(100L);
        assertThat(service.getRequestById(101L, admin).id()).isEqualTo(101L);

        verify(requestRepository).findWithDetailsById(999L);
    }

    @Test
    void getRequestHistoryShouldEnforceSameIdorAndReturnChronologicalDtos() {
        UserEntity owner = user(7L, "Владелец");
        RequestEntity req = pendingReq(100L, owner, null, Instant.parse("2026-12-10T10:00:00Z"));
        when(requestRepository.findWithDetailsById(100L)).thenReturn(Optional.of(req));
        when(requestRepository.findWithDetailsById(999L)).thenReturn(Optional.empty());

        RequestStatusHistoryEntity h1 = new RequestStatusHistoryEntity();
        h1.setId(1L);
        h1.setRequest(req);
        h1.setFromStatus(null);
        h1.setToStatus(RequestStatus.PENDING);
        h1.setChangedByUser(owner);
        h1.setChangedAt(Instant.parse("2026-12-10T10:00:00Z"));

        RequestStatusHistoryEntity h2 = new RequestStatusHistoryEntity();
        h2.setId(2L);
        h2.setRequest(req);
        h2.setFromStatus(RequestStatus.PENDING);
        h2.setToStatus(RequestStatus.EXPIRED);
        h2.setChangedByUser(null);
        h2.setComment("Auto expired");
        h2.setChangedAt(Instant.parse("2026-12-11T10:00:00Z"));

        when(requestStatusHistoryRepository.findByRequestIdInOrderByChangedAtAscIdAsc(List.of(100L)))
                .thenReturn(List.of(h1, h2));

        assertThatThrownBy(() -> service.getRequestHistory(100L, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.getRequestHistory(0L, principal(7L, RoleCode.STUDENT, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRequestHistory(999L, principal(1L, RoleCode.ADMIN, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getRequestHistory(100L, principal(8L, RoleCode.STUDENT, null)))
                .isInstanceOf(ForbiddenException.class);

        List<RequestStatusHistoryDto> history = service.getRequestHistory(100L, principal(7L, RoleCode.STUDENT, null));
        assertThat(history).hasSize(2);
        assertThat(history.get(0).fromStatus()).isNull();
        assertThat(history.get(0).toStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(history.get(0).changedByUserId()).isEqualTo(7L);
        assertThat(history.get(0).changedByFullName()).isEqualTo("Владелец");
        assertThat(history.get(1).changedByUserId()).isNull();
        assertThat(history.get(1).changedByFullName()).isNull();
        assertThat(history.get(1).comment()).isEqualTo("Auto expired");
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
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setFullName(fullName);
        user.setTrusted(false);
        return user;
    }

    private static TaskTypeEntity taskType(Long id, String code, String name) {
        TaskTypeEntity tt = new TaskTypeEntity();
        tt.setId(id);
        tt.setCode(code);
        tt.setName(name);
        return tt;
    }

    private static RequestEntity pendingReq(Long id, UserEntity user, TaskTypeEntity taskType, Instant createdAt) {
        RequestEntity entity = new RequestEntity();
        entity.setId(id);
        entity.setUser(user);
        entity.setTaskType(taskType);
        entity.setPurpose("Цель " + id);
        entity.setUsageLocation("D412");
        entity.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        entity.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        entity.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));
        entity.setStatus(RequestStatus.PENDING);
        entity.setCreatedAt(createdAt);
        return entity;
    }
}
