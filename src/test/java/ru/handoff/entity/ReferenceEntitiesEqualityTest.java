package ru.handoff.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceEntitiesEqualityTest {

    @Test
    void bookingSettingEntityShouldCompareBySettingKeySafely() {
        BookingSettingEntity first = new BookingSettingEntity();
        first.setSettingKey("default_max_booking_days");
        first.setSettingValue("14");
        first.setValueType(SettingValueType.INT);

        BookingSettingEntity second = new BookingSettingEntity();
        second.setSettingKey("default_max_booking_days");
        second.setSettingValue("21");
        second.setValueType(SettingValueType.INT);

        BookingSettingEntity different = new BookingSettingEntity();
        different.setSettingKey("allow_student_extensions");
        different.setSettingValue("true");
        different.setValueType(SettingValueType.BOOLEAN);

        BookingSettingEntity transientSetting = new BookingSettingEntity();

        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first).isNotEqualTo(transientSetting);
        assertThat(transientSetting).isNotEqualTo(new BookingSettingEntity());
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("default_max_booking_days");
        assertThat(first.toString()).contains("default_max_booking_days");
    }

    @Test
    void numericIdReferenceEntitiesShouldCompareByIdSafely() {
        EquipmentCategoryEntity cat1 = new EquipmentCategoryEntity();
        cat1.setId(1L);
        EquipmentCategoryEntity cat2 = new EquipmentCategoryEntity();
        cat2.setId(1L);
        EquipmentCategoryEntity catTransient = new EquipmentCategoryEntity();

        TaskTypeEntity task1 = new TaskTypeEntity();
        task1.setId(1L);

        StorageLocationEntity loc1 = new StorageLocationEntity();
        loc1.setId(1L);
        StorageLocationEntity loc2 = new StorageLocationEntity();
        loc2.setId(2L);

        assertThat(cat1).isEqualTo(cat2);
        assertThat(cat1.hashCode()).isEqualTo(cat2.hashCode());
        assertThat(cat1).isNotEqualTo(catTransient);
        assertThat(cat1).isNotEqualTo(task1);
        assertThat(loc1).isNotEqualTo(loc2);
    }
}
