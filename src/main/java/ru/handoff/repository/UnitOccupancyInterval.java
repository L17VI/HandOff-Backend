package ru.handoff.repository;

import java.time.Instant;

/**
 * Projection representing a single occupied time interval for a physical equipment unit.
 */
public record UnitOccupancyInterval(
        Long unitId,
        Instant startDate,
        Instant endDate
) {
}
