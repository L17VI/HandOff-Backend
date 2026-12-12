package ru.handoff.repository;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EquipmentUnitSpecificationsTest {

    @Test
    void sanitizeIdsShouldFilterNullsAndDeduplicate() {
        assertThat(EquipmentUnitSpecifications.sanitizeIds(null)).isEmpty();
        assertThat(EquipmentUnitSpecifications.sanitizeIds(List.of())).isEmpty();
        assertThat(EquipmentUnitSpecifications.sanitizeIds(Arrays.asList(null, 5L, 2L, 5L, null)))
                .containsExactly(5L, 2L);
    }
}
