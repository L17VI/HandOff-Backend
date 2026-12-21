package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.ReturnIssueType;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.ReturnIssueRepository;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequestDetailAssemblerTest {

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

    private RequestDetailAssembler assembler;

    @BeforeEach
    void setUp() {
        assembler = new RequestDetailAssembler(
                requestItemRepository,
                requestItemUnitRepository,
                requestExtensionRepository,
                returnIssueRepository,
                requestStatusHistoryRepository,
                equipmentUnitRepository,
                availabilityService
        );
    }

    @Test
    void assembleCreatedShouldHideAssignedUnitsWhenStatusIsNotVisible() {
        UserEntity user = user(7L, "Иван", false);
        EquipmentModelEntity model = model(12L, "Epson");
        StorageLocationEntity loc = location(1L, "Коробка 4");
        EquipmentUnitEntity unit = unit(31L, model, OwnerInfo.UNIVERSITY, loc);

        RequestEntity pending = request(104L, user, RequestStatus.PENDING, null);
        RequestItemEntity item = item(201L, pending, model, 1);

        RequestDetailDto dto = assembler.assembleCreated(
                pending,
                List.of(item),
                Map.of(201L, List.of(unit)),
                true,
                false
        );

        assertThat(dto.items().getFirst().assignedUnits()).isEmpty();
        assertThat(dto.extensions()).isEmpty();
        assertThat(dto.returnIssues()).isEmpty();
        verifyNoInteractions(requestItemRepository, requestItemUnitRepository,
                requestExtensionRepository, returnIssueRepository);
    }

    @Test
    void assembleAllShouldBatchLoadAndComputeFlagsWithoutNPlusOne() {
        assertThat(assembler.assembleAll(List.of())).isEmpty();

        UserEntity student = user(7L, "Иван", false);
        EquipmentModelEntity model = model(12L, "Epson");
        StorageLocationEntity loc = location(1L, "Коробка 4");
        EquipmentUnitEntity uniUnit = unit(31L, model, OwnerInfo.UNIVERSITY, loc);
        EquipmentUnitEntity adminUnit = unit(32L, model, OwnerInfo.PERSONAL_ADMIN, loc);

        RequestEntity pending = request(101L, student, RequestStatus.PENDING, null);
        RequestEntity returnedVerified = request(102L, student, RequestStatus.RETURNED, 2L);

        RequestItemEntity pendingItem = item(201L, pending, model, 1);
        RequestItemEntity returnedItem = item(202L, returnedVerified, model, 1);

        RequestItemUnitEntity returnedLink = new RequestItemUnitEntity();
        returnedLink.setId(301L);
        returnedLink.setRequestItem(returnedItem);
        returnedLink.setUnit(uniUnit);

        RequestExtensionEntity ext = new RequestExtensionEntity();
        ext.setId(401L);
        ext.setRequest(returnedVerified);
        ext.setRequestedByUser(student);
        ext.setOldEndDate(returnedVerified.getEndDate());
        ext.setNewEndDate(returnedVerified.getEndDate().plusSeconds(3600));
        ext.setReason("Продление");
        ext.setStatus(RequestExtensionStatus.APPROVED);
        ext.setCreatedAt(Instant.parse("2026-12-20T12:00:00Z"));

        ReturnIssueEntity issue = new ReturnIssueEntity();
        issue.setId(501L);
        issue.setRequest(returnedVerified);
        issue.setUnit(uniUnit);
        issue.setReportedByUser(student);
        issue.setIssueType(ReturnIssueType.DAMAGE);
        issue.setDescription("Царапина");
        issue.setPhotoUrls(List.of("issues/1.jpg"));
        issue.setResolved(true);
        issue.setCreatedAt(Instant.parse("2026-12-20T18:05:00Z"));

        when(requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(101L, 102L)))
                .thenReturn(List.of(pendingItem, returnedItem));
        when(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(List.of(202L)))
                .thenReturn(List.of(returnedLink));
        when(requestExtensionRepository.findByRequestIdInOrderByIdAsc(List.of(101L, 102L)))
                .thenReturn(List.of(ext));
        when(returnIssueRepository.findByRequestIdInOrderByIdAsc(List.of(101L, 102L)))
                .thenReturn(List.of(issue));
        when(equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(Set.of(12L)))
                .thenReturn(List.of(uniUnit, adminUnit));
        when(requestItemRepository.existsOverlappingRequestForModelsExcluding(
                Set.of(12L), RequestDetailAssembler.ACTIVE_QUEUE_STATUSES,
                pending.getStartDate(), pending.getEndDate(), 101L))
                .thenReturn(true);
        when(availabilityService.findOccupiedUnitIds(any(), any())).thenReturn(Set.of());

        List<RequestDetailDto> result = assembler.assembleAll(List.of(pending, returnedVerified));
        assertThat(result).hasSize(2);

        RequestDetailDto pendingDto = result.get(0);
        assertThat(pendingDto.inQueue()).isTrue();
        assertThat(pendingDto.requiresOwnerApproval()).isTrue();
        assertThat(pendingDto.isReturnVerified()).isFalse();
        assertThat(pendingDto.items().getFirst().assignedUnits()).isEmpty();

        RequestDetailDto returnedDto = result.get(1);
        assertThat(returnedDto.inQueue()).isFalse();
        assertThat(returnedDto.requiresOwnerApproval()).isFalse();
        assertThat(returnedDto.isReturnVerified()).isTrue();
        assertThat(returnedDto.items().getFirst().assignedUnits()).hasSize(1);
        assertThat(returnedDto.items().getFirst().assignedUnits().getFirst().storageLocation().boxNumber())
                .isEqualTo("Коробка 4");
        assertThat(returnedDto.extensions()).hasSize(1);
        assertThat(returnedDto.returnIssues()).hasSize(1);
        assertThat(returnedDto.returnIssues().getFirst().isResolved()).isTrue();
    }

    private static UserEntity user(Long id, String name, boolean trusted) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setFullName(name);
        user.setTrusted(trusted);
        return user;
    }

    private static EquipmentModelEntity model(Long id, String name) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setId(id);
        model.setName(name);
        return model;
    }

    private static StorageLocationEntity location(Long id, String box) {
        StorageLocationEntity loc = new StorageLocationEntity();
        loc.setId(id);
        loc.setLocationType(StorageLocationType.AUDITORIUM);
        loc.setBuilding("Корпус D");
        loc.setRoom("D734");
        loc.setSector("Стеллаж A");
        loc.setBoxNumber(box);
        return loc;
    }

    private static EquipmentUnitEntity unit(
            Long id,
            EquipmentModelEntity model,
            OwnerInfo ownerInfo,
            StorageLocationEntity loc
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setId(id);
        unit.setModel(model);
        unit.setInventoryNumber("INV-" + id);
        unit.setOwnerInfo(ownerInfo);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setStorageLocation(loc);
        unit.setBookingBlocked(false);
        return unit;
    }

    private static RequestEntity request(Long id, UserEntity user, RequestStatus status, Long receivedByUserId) {
        RequestEntity req = new RequestEntity();
        req.setId(id);
        req.setUser(user);
        req.setPurpose("Цель");
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(Instant.parse("2026-12-20T09:00:00Z"));
        req.setEndDate(Instant.parse("2026-12-20T18:00:00Z"));
        req.setStatus(status);
        req.setReceivedByUserId(receivedByUserId);
        req.setCreatedAt(Instant.parse("2026-12-15T10:00:00Z"));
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
}
