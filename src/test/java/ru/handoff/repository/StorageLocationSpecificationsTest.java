package ru.handoff.repository;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StorageLocationSpecificationsTest {

    @Test
    void shouldTrimLowercaseAndEscapeLikeWildcards() {
        assertThat(StorageLocationSpecifications.toContainsLikePattern("  Корпус D  "))
                .isEqualTo("%корпус d%");
        assertThat(StorageLocationSpecifications.toContainsLikePattern("100%_test\\box'1"))
                .isEqualTo("%100\\%\\_test\\\\box'1%");
    }
}
