package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.exception.BadRequestException;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.EquipmentUnitSpecifications;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Reusable service encapsulating date-range parsing, occupancy queries, and specification assembly
 * for physical equipment unit availability checks.
 */
@Service
@RequiredArgsConstructor
public class EquipmentUnitAvailabilityService {

    private final EquipmentUnitRepository equipmentUnitRepository;

    public Optional<TimeRange> parseOptionalAvailabilityWindow(
            String rawFrom,
            String rawTo,
            String fromParamName,
            String toParamName
    ) {
        Objects.requireNonNull(fromParamName, "fromParamName must not be null");
        Objects.requireNonNull(toParamName, "toParamName must not be null");

        Instant from = DateTimeInputParser.parseOptionalStartDate(rawFrom, fromParamName);
        Instant to = DateTimeInputParser.parseOptionalEndDate(rawTo, toParamName);

        if (from == null && to == null) {
            return Optional.empty();
        }
        if (from == null || to == null) {
            throw new BadRequestException(
                    fromParamName + " and " + toParamName + " must both be provided together");
        }
        if (!to.isAfter(from)) {
            throw new BadRequestException(toParamName + " must be after " + fromParamName);
        }
        return Optional.of(new TimeRange(from, to));
    }

    @Transactional(readOnly = true)
    public Set<Long> findOccupiedUnitIds(Instant rangeStart, Instant rangeEnd) {
        Objects.requireNonNull(rangeStart, "rangeStart must not be null");
        Objects.requireNonNull(rangeEnd, "rangeEnd must not be null");
        if (!rangeEnd.isAfter(rangeStart)) {
            throw new BadRequestException("Availability interval end must be after start");
        }
        return Set.copyOf(equipmentUnitRepository.findOccupiedUnitIds(rangeStart, rangeEnd));
    }

    @Transactional(readOnly = true)
    public Set<Long> findOccupiedUnitIdsExcludingRequest(
            Instant rangeStart,
            Instant rangeEnd,
            Long excludeRequestId
    ) {
        Objects.requireNonNull(rangeStart, "rangeStart must not be null");
        Objects.requireNonNull(rangeEnd, "rangeEnd must not be null");
        Objects.requireNonNull(excludeRequestId, "excludeRequestId must not be null");
        if (!rangeEnd.isAfter(rangeStart)) {
            throw new BadRequestException("Availability interval end must be after start");
        }
        return Set.copyOf(equipmentUnitRepository.findOccupiedUnitIdsExcludingRequest(
                rangeStart, rangeEnd, excludeRequestId));
    }

    @Transactional(readOnly = true)
    public Specification<EquipmentUnitEntity> buildUnitFilterSpecification(
            Long modelId,
            ConditionStatus conditionStatus,
            OwnerInfo ownerInfo,
            Long storageLocationId,
            TimeRange availabilityWindow,
            boolean includeArchived
    ) {
        if (availabilityWindow == null) {
            return EquipmentUnitSpecifications.withFilters(
                    modelId, conditionStatus, ownerInfo, storageLocationId, false, Set.of(), includeArchived);
        }
        Set<Long> occupiedUnitIds = findOccupiedUnitIds(availabilityWindow.start(), availabilityWindow.end());
        return EquipmentUnitSpecifications.withFilters(
                modelId, conditionStatus, ownerInfo, storageLocationId, true, occupiedUnitIds, includeArchived);
    }

    /**
     * Half-open UTC time interval {@code [start, end)} where {@code end > start}.
     */
    public record TimeRange(Instant start, Instant end) {
        public TimeRange {
            Objects.requireNonNull(start, "start must not be null");
            Objects.requireNonNull(end, "end must not be null");
            if (!end.isAfter(start)) {
                throw new IllegalArgumentException("end must be after start");
            }
        }
    }
}
