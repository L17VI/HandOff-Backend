package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.exception.BadRequestException;
import ru.handoff.repository.EquipmentUnitRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EquipmentUnitAvailabilityServiceTest {

    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;

    private EquipmentUnitAvailabilityService availabilityService;

    @BeforeEach
    void setUp() {
        availabilityService = new EquipmentUnitAvailabilityService(equipmentUnitRepository);
    }

    @Test
    void parseOptionalAvailabilityWindowShouldHandleAbsentSingleAndValidIntervals() {
        assertThat(availabilityService.parseOptionalAvailabilityWindow(null, null, "freeFrom", "freeTo"))
                .isEmpty();
        assertThat(availabilityService.parseOptionalAvailabilityWindow("   ", "", "freeFrom", "freeTo"))
                .isEmpty();

        Optional<EquipmentUnitAvailabilityService.TimeRange> dateOnlyWindow =
                availabilityService.parseOptionalAvailabilityWindow(
                        "2026-12-10", "2026-12-10", "freeFrom", "freeTo");
        assertThat(dateOnlyWindow).isPresent();
        assertThat(dateOnlyWindow.get().start()).isEqualTo(Instant.parse("2026-12-10T09:00:00Z"));
        assertThat(dateOnlyWindow.get().end()).isEqualTo(Instant.parse("2026-12-10T18:00:00Z"));

        assertThatThrownBy(() -> availabilityService.parseOptionalAvailabilityWindow(
                "2026-12-10", null, "freeFrom", "freeTo"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> availabilityService.parseOptionalAvailabilityWindow(
                "  ", "2026-12-10", "freeFrom", "freeTo"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> availabilityService.parseOptionalAvailabilityWindow(
                "2026-12-10T18:00:00Z", "2026-12-10T18:00:00Z", "freeFrom", "freeTo"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> availabilityService.parseOptionalAvailabilityWindow(
                "2026-12-11", "2026-12-10", "freeFrom", "freeTo"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void findOccupiedUnitIdsShouldValidateRangeAndDeduplicateResult() {
        Instant start = Instant.parse("2026-12-10T09:00:00Z");
        Instant end = Instant.parse("2026-12-10T18:00:00Z");
        when(equipmentUnitRepository.findOccupiedUnitIds(start, end)).thenReturn(List.of(31L, 32L, 31L));

        assertThat(availabilityService.findOccupiedUnitIds(start, end))
                .containsExactlyInAnyOrder(31L, 32L);
        verify(equipmentUnitRepository).findOccupiedUnitIds(start, end);

        assertThatThrownBy(() -> availabilityService.findOccupiedUnitIds(end, start))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> availabilityService.findOccupiedUnitIds(start, start))
                .isInstanceOf(BadRequestException.class);
        verifyNoMoreInteractions(equipmentUnitRepository);
    }

    @Test
    void findOccupiedUnitIdsExcludingRequestShouldValidateRangeAndDeduplicateResult() {
        Instant start = Instant.parse("2026-12-10T18:00:00Z");
        Instant end = Instant.parse("2026-12-12T18:00:00Z");
        when(equipmentUnitRepository.findOccupiedUnitIdsExcludingRequest(start, end, 104L))
                .thenReturn(List.of(41L, 42L, 41L));

        assertThat(availabilityService.findOccupiedUnitIdsExcludingRequest(start, end, 104L))
                .containsExactlyInAnyOrder(41L, 42L);
        verify(equipmentUnitRepository).findOccupiedUnitIdsExcludingRequest(start, end, 104L);

        assertThatThrownBy(() -> availabilityService.findOccupiedUnitIdsExcludingRequest(end, start, 104L))
                .isInstanceOf(BadRequestException.class);
        verifyNoMoreInteractions(equipmentUnitRepository);
    }
}
