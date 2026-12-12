package ru.handoff.entity;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import ru.handoff.dto.EquipmentUnitDto;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

class EquipmentUnitEntityTest {

    @Test
    void equalityAndToStringShouldFollowEntityContractWithoutTouchingLazyRelations() {
        EquipmentModelEntity lazyModel = Mockito.mock(EquipmentModelEntity.class);
        StorageLocationEntity lazyLocation = Mockito.mock(StorageLocationEntity.class);

        EquipmentUnitEntity first = new EquipmentUnitEntity();
        first.setId(10L);
        first.setInventoryNumber("INV-001");
        first.setOwnerInfo(OwnerInfo.UNIVERSITY);
        first.setConditionStatus(ConditionStatus.WORKING);
        first.setBookingBlocked(true);
        first.setModel(lazyModel);
        first.setStorageLocation(lazyLocation);

        EquipmentUnitEntity second = new EquipmentUnitEntity();
        second.setId(10L);
        second.setInventoryNumber("INV-002");

        EquipmentUnitEntity different = new EquipmentUnitEntity();
        different.setId(11L);

        EquipmentUnitEntity transientUnit = new EquipmentUnitEntity();

        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first).isNotEqualTo(transientUnit);
        assertThat(transientUnit).isNotEqualTo(new EquipmentUnitEntity());
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("10");

        String text = first.toString();
        assertThat(text)
                .contains("id=10")
                .contains("INV-001")
                .contains("UNIVERSITY")
                .contains("WORKING")
                .contains("isBookingBlocked=true")
                .doesNotContain("model=")
                .doesNotContain("storageLocation=");

        verifyNoInteractions(lazyModel, lazyLocation);
    }

    @Test
    void prePersistShouldPopulateCreatedAtOnlyWhenNullAndDtoShouldMapFields() {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.onCreate();
        assertThat(unit.getCreatedAt()).isNotNull();

        Instant fixed = Instant.parse("2026-12-10T10:00:00Z");
        unit.setCreatedAt(fixed);
        unit.onCreate();
        assertThat(unit.getCreatedAt()).isEqualTo(fixed);

        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setId(12L);
        model.setName("Проектор Epson EB-X41");

        StorageLocationEntity location = new StorageLocationEntity();
        location.setId(3L);
        location.setLocationType(StorageLocationType.AUDITORIUM);
        location.setBuilding("Корпус D");
        location.setRoom("D401");
        location.setSector("Сектор B");
        location.setBoxNumber("Коробка 4");

        unit.setId(31L);
        unit.setModel(model);
        unit.setInventoryNumber("INV-00412");
        unit.setSerialNumber("SN-412");
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setRequiresUniversityPass(true);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setConditionNotes("Исправен");
        unit.setStorageLocation(location);
        unit.setBookingBlocked(false);
        unit.setBlockReason(null);

        EquipmentUnitDto dto = EquipmentUnitDto.from(unit);
        assertThat(dto.id()).isEqualTo(31L);
        assertThat(dto.modelId()).isEqualTo(12L);
        assertThat(dto.modelName()).isEqualTo("Проектор Epson EB-X41");
        assertThat(dto.inventoryNumber()).isEqualTo("INV-00412");
        assertThat(dto.serialNumber()).isEqualTo("SN-412");
        assertThat(dto.ownerInfo()).isEqualTo(OwnerInfo.UNIVERSITY);
        assertThat(dto.requiresUniversityPass()).isTrue();
        assertThat(dto.conditionStatus()).isEqualTo(ConditionStatus.WORKING);
        assertThat(dto.conditionNotes()).isEqualTo("Исправен");
        assertThat(dto.storageLocation().id()).isEqualTo(3L);
        assertThat(dto.storageLocation().boxNumber()).isEqualTo("Коробка 4");
        assertThat(dto.isBookingBlocked()).isFalse();
        assertThat(dto.blockReason()).isNull();
        assertThat(dto.createdAt()).isEqualTo(fixed);
    }
}
