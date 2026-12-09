package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.dto.EventDto;
import ru.handoff.dto.EventRequest;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.EventRepository;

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
class EventServiceTest {

    private static final Sort EXPECTED_SORT = Sort.by(
            Sort.Order.asc("startDate"),
            Sort.Order.asc("id")
    );

    @Mock
    private EventRepository eventRepository;

    private EventService service;

    @BeforeEach
    void setUp() {
        service = new EventService(eventRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getEventsShouldFilterWithSortAndRejectInvertedDateRange() {
        EventEntity entity = new EventEntity();
        entity.setId(5L);
        entity.setTitle("Выставка");
        entity.setEventType(EventType.EXTERNAL);
        entity.setStartDate(Instant.parse("2026-12-10T09:00:00Z"));
        entity.setEndDate(Instant.parse("2026-12-10T18:00:00Z"));
        entity.setCreatedByUserId(1L);

        when(eventRepository.findAll(any(Specification.class), eq(EXPECTED_SORT)))
                .thenReturn(List.of(entity));

        List<EventDto> result = service.getEvents("2026-12-10", "2026-12-10", EventType.EXTERNAL);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().title()).isEqualTo("Выставка");
        verify(eventRepository).findAll(any(Specification.class), eq(EXPECTED_SORT));

        assertThatThrownBy(() -> service.getEvents("2026-12-12", "2026-12-10", null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void createAndUpdateEventShouldNormalizeFieldsPreserveCreatorAndValidateBounds() {
        when(eventRepository.save(any(EventEntity.class))).thenAnswer(invocation -> {
            EventEntity saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(12L);
            }
            return saved;
        });

        EventDto created = service.createEvent(new EventRequest(
                "  Хакатон  ",
                EventType.INTERNAL,
                "   ",
                "  Описание  ",
                "2026-12-10",
                "2026-12-10"
        ), 42L);

        assertThat(created.id()).isEqualTo(12L);
        assertThat(created.title()).isEqualTo("Хакатон");
        assertThat(created.venue()).isNull();
        assertThat(created.description()).isEqualTo("Описание");
        assertThat(created.startDate()).isEqualTo(Instant.parse("2026-12-10T09:00:00Z"));
        assertThat(created.endDate()).isEqualTo(Instant.parse("2026-12-10T18:00:00Z"));
        assertThat(created.createdByUserId()).isEqualTo(42L);

        EventEntity existing = new EventEntity();
        existing.setId(12L);
        existing.setCreatedByUserId(42L);
        existing.setCreatedAt(Instant.parse("2026-12-01T10:00:00Z"));
        when(eventRepository.findById(12L)).thenReturn(Optional.of(existing));

        EventDto updated = service.updateEvent(12L, new EventRequest(
                "  Обновлённый хакатон ",
                EventType.EXTERNAL,
                "  Артэтаж ",
                " ",
                "2026-12-11T12:00:00+03:00",
                "2026-12-11T21:00:00+03:00"
        ));

        assertThat(updated.title()).isEqualTo("Обновлённый хакатон");
        assertThat(updated.eventType()).isEqualTo(EventType.EXTERNAL);
        assertThat(updated.venue()).isEqualTo("Артэтаж");
        assertThat(updated.description()).isNull();
        assertThat(updated.startDate()).isEqualTo(Instant.parse("2026-12-11T09:00:00Z"));
        assertThat(updated.endDate()).isEqualTo(Instant.parse("2026-12-11T18:00:00Z"));
        assertThat(updated.createdByUserId()).isEqualTo(42L);
        assertThat(existing.getCreatedAt()).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
    }

    @Test
    void shouldRejectInvalidCreateUpdateAndMissingEvents() {
        assertThatThrownBy(() -> service.createEvent(
                new EventRequest("Title", EventType.INTERNAL, null, null, "2026-12-10", "2026-12-10"),
                null
        )).isInstanceOf(UnauthorizedException.class);
        verifyNoInteractions(eventRepository);

        assertThatThrownBy(() -> service.createEvent(
                new EventRequest("   ", EventType.INTERNAL, null, null, "2026-12-10", "2026-12-10"),
                1L
        )).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEvent(
                new EventRequest("Title", EventType.INTERNAL, "V".repeat(256), null, "2026-12-10", "2026-12-10"),
                1L
        )).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEvent(
                new EventRequest(
                        "Title",
                        EventType.INTERNAL,
                        null,
                        null,
                        "2026-12-10T09:00:00Z",
                        "2026-12-10T09:00:00Z"
                ),
                1L
        )).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createEvent(
                new EventRequest(
                        "Title",
                        EventType.INTERNAL,
                        null,
                        null,
                        "2026-12-10T10:00:00Z",
                        "2026-12-10T09:00:00Z"
                ),
                1L
        )).isInstanceOf(BadRequestException.class);

        when(eventRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getEventById(999L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updateEvent(
                999L,
                new EventRequest("Title", EventType.INTERNAL, null, null, "2026-12-10", "2026-12-10")
        )).isInstanceOf(ResourceNotFoundException.class);
    }
}
