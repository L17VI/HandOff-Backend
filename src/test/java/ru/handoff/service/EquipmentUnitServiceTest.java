package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.dto.CreateEquipmentUnitRequest;
import ru.handoff.dto.EquipmentUnitDto;
import ru.handoff.dto.UpdateEquipmentUnitRequest;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.StorageLocationRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EquipmentUnitServiceTest {

    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;

    @Mock
    private EquipmentModelRepository equipmentModelRepository;

    @Mock
    private StorageLocationRepository storageLocationRepository;

    @Mock
    private RequestItemUnitRepository requestItemUnitRepository;

    private EquipmentUnitAvailabilityService availabilityService;
    private EquipmentUnitService service;

    @BeforeEach
    void setUp() {
        availabilityService = new EquipmentUnitAvailabilityService(equipmentUnitRepository);
        service = new EquipmentUnitService(
                equipmentUnitRepository,
                equipmentModelRepository,
                storageLocationRepository,
                requestItemUnitRepository,
                availabilityService
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void getEquipmentUnitsShouldQuerySortedWithOptionalAvailabilityWindow() {
        EquipmentModelEntity model = model(12L, "Проектор Epson EB-X41");
        StorageLocationEntity location = location(3L, "D401");
        EquipmentUnitEntity unit = unit(31L, model, "INV-001", location);

        when(equipmentUnitRepository.findOccupiedUnitIds(
                Instant.parse("2026-12-10T09:00:00Z"),
                Instant.parse("2026-12-10T18:00:00Z")
        )).thenReturn(List.of(99L));
        when(equipmentUnitRepository.findAll(any(Specification.class), eq(Sort.by(Sort.Direction.ASC, "id"))))
                .thenReturn(List.of(unit));

        List<EquipmentUnitDto> result = service.getEquipmentUnits(
                12L,
                ConditionStatus.WORKING,
                OwnerInfo.UNIVERSITY,
                3L,
                "2026-12-10",
                "2026-12-10",
                false
        );

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().id()).isEqualTo(31L);
        assertThat(result.getFirst().inventoryNumber()).isEqualTo("INV-001");
        verify(equipmentUnitRepository).findOccupiedUnitIds(
                Instant.parse("2026-12-10T09:00:00Z"),
                Instant.parse("2026-12-10T18:00:00Z")
        );

        assertThatThrownBy(() -> service.getEquipmentUnits(null, null, null, null, "2026-12-10", null, false))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getEquipmentUnits(
                null, null, null, null, "2026-12-10T18:00:00Z", "2026-12-10T18:00:00Z", false))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void createShouldNormalizeFieldsAndForceUnblockedInitialState() {
        EquipmentModelEntity model = model(12L, "Проектор Epson");
        StorageLocationEntity location = location(4L, "D734");

        when(equipmentModelRepository.findById(12L)).thenReturn(Optional.of(model));
        when(storageLocationRepository.findById(4L)).thenReturn(Optional.of(location));
        when(equipmentUnitRepository.existsByInventoryNumberIgnoreCase("INV-100")).thenReturn(false);
        when(equipmentUnitRepository.saveAndFlush(any(EquipmentUnitEntity.class))).thenAnswer(inv -> {
            EquipmentUnitEntity saved = inv.getArgument(0);
            saved.setId(50L);
            saved.setCreatedAt(Instant.parse("2026-12-12T10:00:00Z"));
            return saved;
        });

        EquipmentUnitDto dto = service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                12L,
                "  INV-100  ",
                "   ",
                OwnerInfo.PERSONAL_ADMIN,
                true,
                ConditionStatus.WORKING,
                "   ",
                4L
        ));

        assertThat(dto.id()).isEqualTo(50L);
        assertThat(dto.inventoryNumber()).isEqualTo("INV-100");
        assertThat(dto.serialNumber()).isNull();
        assertThat(dto.conditionNotes()).isNull();
        assertThat(dto.ownerInfo()).isEqualTo(OwnerInfo.PERSONAL_ADMIN);
        assertThat(dto.requiresUniversityPass()).isTrue();
        assertThat(dto.isBookingBlocked()).isFalse();
        assertThat(dto.blockReason()).isNull();
        assertThat(dto.storageLocation().id()).isEqualTo(4L);
    }

    @Test
    void updateShouldSupportBlockingAndClearingBlockReasonOnUnblock() {
        EquipmentModelEntity model = model(12L, "Проектор Epson");
        StorageLocationEntity loc = location(4L, "D734");
        EquipmentUnitEntity existing = unit(50L, model, "INV-100", loc);

        when(equipmentUnitRepository.findWithDetailsById(50L)).thenReturn(Optional.of(existing));
        when(equipmentModelRepository.findById(12L)).thenReturn(Optional.of(model));
        when(storageLocationRepository.findById(4L)).thenReturn(Optional.of(loc));
        when(equipmentUnitRepository.existsByInventoryNumberIgnoreCaseAndIdNot("INV-100", 50L)).thenReturn(false);
        when(equipmentUnitRepository.saveAndFlush(any(EquipmentUnitEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        EquipmentUnitDto blocked = service.updateEquipmentUnit(50L, new UpdateEquipmentUnitRequest(
                12L,
                "INV-100",
                "  SN-99 ",
                OwnerInfo.UNIVERSITY,
                false,
                ConditionStatus.IN_REPAIR,
                "  Лампа в сервисе ",
                4L,
                true,
                "  На диагностике  "
        ));

        assertThat(blocked.conditionStatus()).isEqualTo(ConditionStatus.IN_REPAIR);
        assertThat(blocked.conditionNotes()).isEqualTo("Лампа в сервисе");
        assertThat(blocked.serialNumber()).isEqualTo("SN-99");
        assertThat(blocked.isBookingBlocked()).isTrue();
        assertThat(blocked.blockReason()).isEqualTo("На диагностике");

        EquipmentUnitDto unblocked = service.updateEquipmentUnit(50L, new UpdateEquipmentUnitRequest(
                12L,
                "INV-100",
                null,
                OwnerInfo.UNIVERSITY,
                false,
                ConditionStatus.WORKING,
                null,
                4L,
                false,
                "Устаревшая причина"
        ));

        assertThat(unblocked.isBookingBlocked()).isFalse();
        assertThat(unblocked.blockReason()).isNull();
    }

    @Test
    void shouldRejectInvalidInputsConflictsAndMissingEntities() {
        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                0L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "   ", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "I".repeat(101), null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "INV-1", "S".repeat(151), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "INV-1", null, null, false, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "INV-1", null, OwnerInfo.UNIVERSITY, null, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "INV-1", null, OwnerInfo.UNIVERSITY, false, null, null, 1L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                1L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 0L)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.updateEquipmentUnit(1L, new UpdateEquipmentUnitRequest(
                1L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L, null, null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.updateEquipmentUnit(1L, new UpdateEquipmentUnitRequest(
                1L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L, true, "   ")))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(equipmentUnitRepository, equipmentModelRepository, storageLocationRepository);

        when(equipmentModelRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                999L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 1L)))
                .isInstanceOf(ResourceNotFoundException.class);

        when(equipmentModelRepository.findById(12L)).thenReturn(Optional.of(model(12L, "M")));
        when(storageLocationRepository.findById(888L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                12L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 888L)))
                .isInstanceOf(ResourceNotFoundException.class);

        when(storageLocationRepository.findById(4L)).thenReturn(Optional.of(location(4L, "D734")));
        when(equipmentUnitRepository.existsByInventoryNumberIgnoreCase("INV-DUP")).thenReturn(true);
        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                12L, "INV-DUP", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 4L)))
                .isInstanceOf(ConflictException.class);

        when(equipmentUnitRepository.existsByInventoryNumberIgnoreCase("INV-RACE")).thenReturn(false);
        when(equipmentUnitRepository.saveAndFlush(any(EquipmentUnitEntity.class)))
                .thenThrow(new DataIntegrityViolationException("unique violation"));
        assertThatThrownBy(() -> service.createEquipmentUnit(new CreateEquipmentUnitRequest(
                12L, "INV-RACE", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 4L)))
                .isInstanceOf(ConflictException.class);

        when(equipmentUnitRepository.findWithDetailsById(777L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateEquipmentUnit(777L, new UpdateEquipmentUnitRequest(
                12L, "INV-1", null, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, null, 4L, false, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static EquipmentModelEntity model(Long id, String name) {
        EquipmentModelEntity entity = new EquipmentModelEntity();
        entity.setId(id);
        entity.setName(name);
        return entity;
    }

    private static StorageLocationEntity location(Long id, String room) {
        StorageLocationEntity entity = new StorageLocationEntity();
        entity.setId(id);
        entity.setLocationType(StorageLocationType.AUDITORIUM);
        entity.setRoom(room);
        return entity;
    }

    private static EquipmentUnitEntity unit(
            Long id,
            EquipmentModelEntity model,
            String inventoryNumber,
            StorageLocationEntity location
    ) {
        EquipmentUnitEntity entity = new EquipmentUnitEntity();
        entity.setId(id);
        entity.setModel(model);
        entity.setInventoryNumber(inventoryNumber);
        entity.setOwnerInfo(OwnerInfo.UNIVERSITY);
        entity.setConditionStatus(ConditionStatus.WORKING);
        entity.setStorageLocation(location);
        entity.setCreatedAt(Instant.parse("2026-12-01T00:00:00Z"));
        return entity;
    }
}
