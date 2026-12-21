package ru.handoff.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.EventRequest;
import ru.handoff.entity.EventType;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.service.EventService;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class EventControllerTest {

    @Mock
    private EventService eventService;

    @Test
    void createEventShouldRejectNullPrincipalWithUnauthorizedException() {
        EventController controller = new EventController(eventService);

        assertThatThrownBy(() -> controller.getEvents(null, null, null, false, null))
                .isInstanceOf(UnauthorizedException.class);

        assertThatThrownBy(() -> controller.createEvent(
                new EventRequest("Test", EventType.INTERNAL, null, null, "2026-12-10", "2026-12-10"),
                null
        )).isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(eventService);
    }
}
