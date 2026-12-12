package ru.handoff.entity;

import org.junit.jupiter.api.Test;
import ru.handoff.dto.EquipmentModelDto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EquipmentModelEntityTest {

    @Test
    void equalityAndToStringShouldFollowEntityContractWithoutTouchingLazyRelations() {
        EquipmentModelEntity first = new EquipmentModelEntity();
        first.setId(10L);
        first.setName("Проектор Epson EB-685W");
        first.setBrand("Epson");
        first.setModel("EB-685W");
        first.setBookingBlocked(true);

        EquipmentModelEntity second = new EquipmentModelEntity();
        second.setId(10L);
        second.setName("Другое имя");

        EquipmentModelEntity different = new EquipmentModelEntity();
        different.setId(11L);

        EquipmentModelEntity transientEntity = new EquipmentModelEntity();

        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first).isNotEqualTo(transientEntity);
        assertThat(transientEntity).isNotEqualTo(new EquipmentModelEntity());
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("10");

        assertThat(first.toString())
                .contains("id=10")
                .contains("Epson")
                .doesNotContain("category=")
                .doesNotContain("allowedTaskTypes=");
    }

    @Test
    void dtoShouldDeepCopySpecsWithNullValuesSafelyAndSortTaskTypesById() {
        EquipmentCategoryEntity category = new EquipmentCategoryEntity();
        category.setId(1L);
        category.setCode("PROJECTOR");
        category.setName("Проекторы");

        TaskTypeEntity tt2 = new TaskTypeEntity();
        tt2.setId(2L);
        tt2.setCode("DEFENSE");
        tt2.setName("Защита");

        TaskTypeEntity tt1 = new TaskTypeEntity();
        tt1.setId(1L);
        tt1.setCode("EXHIBITION");
        tt1.setName("Выставка");

        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("nullable", null);
        List<String> ports = new ArrayList<>(List.of("HDMI"));

        Map<String, Object> specs = new LinkedHashMap<>();
        specs.put("lumens", 3600);
        specs.put("nullableRoot", null);
        specs.put("ports", ports);
        specs.put("nested", nested);

        EquipmentModelEntity entity = new EquipmentModelEntity();
        entity.setId(5L);
        entity.setName("Epson EB-685W");
        entity.setCategory(category);
        entity.setSpecs(specs);
        entity.getAllowedTaskTypes().add(tt2);
        entity.getAllowedTaskTypes().add(tt1);
        entity.setCreatedAt(Instant.parse("2026-12-12T00:00:00Z"));

        EquipmentModelDto dto = EquipmentModelDto.from(entity, 14, 24);

        // Mutating original collections must not leak into DTO
        specs.put("injected", "bad");
        nested.put("injected", "bad");
        ports.add("VGA");

        assertThat(dto.specs()).containsEntry("lumens", 3600);
        assertThat(dto.specs()).containsEntry("nullableRoot", null);
        assertThat(dto.specs()).doesNotContainKey("injected");
        assertThat(dto.specs().get("ports")).isEqualTo(List.of("HDMI"));
        assertThat(((Map<?, ?>) dto.specs().get("nested")).containsKey("nullable")).isTrue();
        assertThat(((Map<?, ?>) dto.specs().get("nested")).get("nullable")).isNull();
        assertThat(((Map<?, ?>) dto.specs().get("nested")).containsKey("injected")).isFalse();

        assertThatThrownBy(() -> dto.specs().put("x", 1))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(dto.allowedTaskTypes()).extracting(t -> t.id()).containsExactly(1L, 2L);
    }
}
