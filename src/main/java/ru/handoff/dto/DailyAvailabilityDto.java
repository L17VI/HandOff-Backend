package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;

/**
 * Aggregated per-day unit availability counts without exposing request or student details.
 */
public record DailyAvailabilityDto(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        LocalDate date,
        int totalUnits,
        int occupiedUnits,
        int availableUnits
) {
}
