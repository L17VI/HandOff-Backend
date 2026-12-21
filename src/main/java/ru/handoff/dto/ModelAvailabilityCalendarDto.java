package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.util.List;

/**
 * Aggregated daily availability calendar for an equipment model across a bounded date range.
 */
public record ModelAvailabilityCalendarDto(
        Long modelId,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        LocalDate from,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        LocalDate to,
        int totalWorkingUnits,
        @JsonProperty("isBookingBlocked")
        boolean isBookingBlocked,
        @JsonProperty("isArchived")
        boolean isArchived,
        List<DailyAvailabilityDto> days
) {

    public ModelAvailabilityCalendarDto {
        days = days == null ? List.of() : List.copyOf(days);
    }
}
