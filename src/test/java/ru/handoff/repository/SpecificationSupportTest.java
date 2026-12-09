package ru.handoff.repository;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpecificationSupportTest {

    @Test
    void shouldTrimLowercaseAndEscapeLikeWildcards() {
        assertThat(SpecificationSupport.toContainsLikePattern("  Ivanov_100%\\Test'  "))
                .isEqualTo("%ivanov\\_100\\%\\\\test'%");
    }
}
