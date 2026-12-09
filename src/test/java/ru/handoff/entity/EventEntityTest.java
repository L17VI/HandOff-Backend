package ru.handoff.entity;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EventEntityTest {

    @Test
    void eventEntityShouldCompareByIdSafelyAndPopulateCreatedAtOnPrePersist() {
        EventEntity first = new EventEntity();
        first.setId(10L);
        first.setTitle("День открытых дверей");
        first.setEventType(EventType.INTERNAL);
        first.setStartDate(Instant.parse("2026-12-10T09:00:00Z"));
        first.setEndDate(Instant.parse("2026-12-10T18:00:00Z"));
        first.setCreatedByUserId(1L);

        EventEntity second = new EventEntity();
        second.setId(10L);
        second.setTitle("Другое название");

        EventEntity different = new EventEntity();
        different.setId(11L);

        EventEntity transientEntity = new EventEntity();
        transientEntity.onCreate();

        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first).isNotEqualTo(transientEntity);
        assertThat(transientEntity).isNotEqualTo(new EventEntity());
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("10");
        assertThat(transientEntity.getCreatedAt()).isNotNull();
        assertThat(first.toString()).contains("День открытых дверей", "INTERNAL");
    }
}
