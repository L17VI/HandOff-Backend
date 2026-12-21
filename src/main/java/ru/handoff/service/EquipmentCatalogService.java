package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.DailyAvailabilityDto;
import ru.handoff.dto.EquipmentModelDetailDto;
import ru.handoff.dto.ModelAvailabilityCalendarDto;
import ru.handoff.dto.ModelRecommendationDto;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RecommendationSourceType;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentModelSpecifications;
import ru.handoff.repository.EquipmentRecommendationRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.UnitOccupancyInterval;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.EquipmentUnitAvailabilityService.TimeRange;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Read-side service assembling the equipment catalog listing and detailed model cards
 * with batch-loaded units, availability counts, generalized storage sectors, and recommendations.
 */
@Service
@RequiredArgsConstructor
public class EquipmentCatalogService {

    static final String EXTERNAL_AVAILABILITY_NOTE = "Уточнить доступность";
    static final long MAX_AVAILABILITY_RANGE_DAYS = 90L;
    private static final List<RequestStatus> AVAILABILITY_OCCUPIED_STATUSES = List.of(
            RequestStatus.APPROVED,
            RequestStatus.ISSUED,
            RequestStatus.OVERDUE,
            RequestStatus.DISPUTE
    );
    private static final Sort ORDER_BY_ID_ASC = Sort.by(Sort.Direction.ASC, "id");
    private static final Comparator<ModelRecommendationDto> RECOMMENDATION_ORDER = Comparator
            .comparingInt((ModelRecommendationDto r) -> r.sourceType() == RecommendationSourceType.MODEL ? 0 : 1)
            .thenComparing(ModelRecommendationDto::id, Comparator.nullsLast(Comparator.naturalOrder()));

    private final EquipmentModelRepository equipmentModelRepository;
    private final EquipmentUnitRepository equipmentUnitRepository;
    private final EquipmentRecommendationRepository equipmentRecommendationRepository;
    private final BookingSettingRepository bookingSettingRepository;
    private final EquipmentUnitAvailabilityService availabilityService;

    @Transactional(readOnly = true)
    public List<EquipmentModelDetailDto> getCatalog(
            Long categoryId,
            Long taskTypeId,
            String rawStartDate,
            String rawEndDate,
            String search,
            boolean includeBlocked,
            boolean includeArchived,
            AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (includeBlocked && !principal.hasRole(RoleCode.ADMIN)) {
            throw new ForbiddenException("Only ADMIN can request blocked or unavailable equipment models");
        }
        if (categoryId != null && categoryId <= 0) {
            throw new BadRequestException("categoryId must be a positive number");
        }
        if (taskTypeId != null && taskTypeId <= 0) {
            throw new BadRequestException("taskTypeId must be a positive number");
        }

        boolean effectiveIncludeArchived = includeArchived
                && (principal.hasRole(RoleCode.ADMIN) || principal.hasRole(RoleCode.CURATOR));

        Optional<TimeRange> availabilityWindow = availabilityService.parseOptionalAvailabilityWindow(
                rawStartDate, rawEndDate, "startDate", "endDate");
        String normalizedSearch = TextNormalizer.normalizeOptional(search);

        Specification<EquipmentModelEntity> spec = EquipmentModelSpecifications.withFilters(
                categoryId, taskTypeId, normalizedSearch, includeBlocked, effectiveIncludeArchived);
        List<EquipmentModelEntity> models = equipmentModelRepository.findAll(spec, ORDER_BY_ID_ASC);
        if (models.isEmpty()) {
            return List.of();
        }
        return buildDetailDtos(models, availabilityWindow.orElse(null));
    }

    @Transactional(readOnly = true)
    public EquipmentModelDetailDto getModelDetails(Long id, String rawStartDate, String rawEndDate) {
        if (id == null || id <= 0) {
            throw new BadRequestException("Equipment model id must be a positive number");
        }
        Optional<TimeRange> availabilityWindow = availabilityService.parseOptionalAvailabilityWindow(
                rawStartDate, rawEndDate, "startDate", "endDate");

        EquipmentModelEntity model = equipmentModelRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment model with id " + id + " was not found"));
        return buildDetailDtos(List.of(model), availabilityWindow.orElse(null)).getFirst();
    }

    @Transactional(readOnly = true)
    public ModelAvailabilityCalendarDto getModelAvailability(Long id, String rawFrom, String rawTo) {
        if (id == null || id <= 0) {
            throw new BadRequestException("Equipment model id must be a positive number");
        }
        LocalDate from = parseCalendarDate(rawFrom, "from");
        LocalDate to = parseCalendarDate(rawTo, "to");
        if (to.isBefore(from)) {
            throw new BadRequestException("to must not be before from");
        }
        long inclusiveDays = ChronoUnit.DAYS.between(from, to) + 1;
        if (inclusiveDays > MAX_AVAILABILITY_RANGE_DAYS) {
            throw new BadRequestException("Availability range must not exceed 90 days");
        }

        EquipmentModelEntity model = equipmentModelRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment model with id " + id + " was not found"));

        List<EquipmentUnitEntity> workingUnits =
                equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(List.of(id));
        int totalWorkingUnits = workingUnits.size();
        boolean modelUnavailable = model.isArchived() || model.isBookingBlocked();

        List<UnitOccupancyInterval> intervals = List.of();
        if (totalWorkingUnits > 0 && !modelUnavailable) {
            List<Long> unitIds = workingUnits.stream()
                    .map(EquipmentUnitEntity::getId)
                    .toList();
            Instant windowStart = from.atStartOfDay(ZoneOffset.UTC).toInstant();
            Instant windowEnd = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            intervals = equipmentUnitRepository.findOccupiedUnitIntervals(
                    unitIds,
                    AVAILABILITY_OCCUPIED_STATUSES,
                    windowStart,
                    windowEnd
            );
        }

        List<DailyAvailabilityDto> days = new ArrayList<>((int) inclusiveDays);
        Set<Long> occupiedOnDay = new HashSet<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            int occupiedCount = 0;
            if (!intervals.isEmpty()) {
                occupiedOnDay.clear();
                Instant dayStart = date.atStartOfDay(ZoneOffset.UTC).toInstant();
                Instant dayEnd = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
                for (UnitOccupancyInterval interval : intervals) {
                    if (interval.startDate().isBefore(dayEnd) && interval.endDate().isAfter(dayStart)) {
                        occupiedOnDay.add(interval.unitId());
                    }
                }
                occupiedCount = occupiedOnDay.size();
            }
            int availableUnits = modelUnavailable ? 0 : Math.max(0, totalWorkingUnits - occupiedCount);
            days.add(new DailyAvailabilityDto(date, totalWorkingUnits, occupiedCount, availableUnits));
        }

        return new ModelAvailabilityCalendarDto(
                model.getId(),
                from,
                to,
                totalWorkingUnits,
                model.isBookingBlocked(),
                model.isArchived(),
                days
        );
    }

    private static LocalDate parseCalendarDate(String rawDate, String paramName) {
        if (rawDate == null || rawDate.isBlank()) {
            throw new BadRequestException(paramName + " must be a valid ISO date (YYYY-MM-DD)");
        }
        try {
            return LocalDate.parse(rawDate.trim());
        } catch (DateTimeParseException ex) {
            throw new BadRequestException(paramName + " must be a valid ISO date (YYYY-MM-DD)");
        }
    }

    private List<EquipmentModelDetailDto> buildDetailDtos(
            List<EquipmentModelEntity> models,
            TimeRange availabilityWindow
    ) {
        List<Long> modelIds = models.stream()
                .map(EquipmentModelEntity::getId)
                .toList();
        Set<Long> categoryIds = models.stream()
                .map(model -> model.getCategory().getId())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        EffectiveBookingLimitsResolver.DefaultBookingLimits defaultLimits =
                EffectiveBookingLimitsResolver.loadDefaultLimits(bookingSettingRepository, models);

        List<EquipmentUnitEntity> workingUnits =
                equipmentUnitRepository.findWorkingUnblockedWithLocationByModelIds(modelIds);
        Map<Long, List<EquipmentUnitEntity>> unitsByModelId = workingUnits.stream()
                .collect(Collectors.groupingBy(unit -> unit.getModel().getId()));

        boolean hasUnblockedModelWithUnits = !workingUnits.isEmpty()
                && models.stream().anyMatch(model -> !model.isBookingBlocked() && !model.isArchived());
        Set<Long> occupiedUnitIds = availabilityWindow != null && hasUnblockedModelWithUnits
                ? availabilityService.findOccupiedUnitIds(availabilityWindow.start(), availabilityWindow.end())
                : Set.of();

        List<EquipmentRecommendationEntity> matchingRecommendations =
                equipmentRecommendationRepository.findMatchingWithDetails(modelIds, categoryIds);
        Map<Long, List<EquipmentRecommendationEntity>> recsByModelId = matchingRecommendations.stream()
                .filter(rec -> rec.getSourceModel() != null)
                .collect(Collectors.groupingBy(rec -> rec.getSourceModel().getId()));
        Map<Long, List<EquipmentRecommendationEntity>> recsByCategoryId = matchingRecommendations.stream()
                .filter(rec -> rec.getSourceCategory() != null)
                .collect(Collectors.groupingBy(rec -> rec.getSourceCategory().getId()));

        List<EquipmentModelDetailDto> result = new ArrayList<>(models.size());
        for (EquipmentModelEntity model : models) {
            result.add(toDetailDto(
                    model,
                    defaultLimits,
                    unitsByModelId.getOrDefault(model.getId(), List.of()),
                    availabilityWindow != null,
                    occupiedUnitIds,
                    recsByModelId.getOrDefault(model.getId(), List.of()),
                    recsByCategoryId.getOrDefault(model.getCategory().getId(), List.of())
            ));
        }
        return result;
    }

    private static EquipmentModelDetailDto toDetailDto(
            EquipmentModelEntity model,
            EffectiveBookingLimitsResolver.DefaultBookingLimits defaultLimits,
            List<EquipmentUnitEntity> workingUnits,
            boolean hasAvailabilityWindow,
            Set<Long> occupiedUnitIds,
            List<EquipmentRecommendationEntity> modelRecommendations,
            List<EquipmentRecommendationEntity> categoryRecommendations
    ) {
        EffectiveBookingLimitsResolver.EffectiveLimits limits =
                EffectiveBookingLimitsResolver.resolve(model, defaultLimits);

        int totalWorkingUnits = workingUnits.size();
        int nonExternalWorkingUnitsCount = 0;
        for (EquipmentUnitEntity unit : workingUnits) {
            if (!isExternalUnit(unit)) {
                nonExternalWorkingUnitsCount++;
            }
        }
        boolean allWorkingUnitsExternal = totalWorkingUnits > 0 && nonExternalWorkingUnitsCount == 0;
        boolean bookable = !model.isBookingBlocked() && !model.isArchived() && nonExternalWorkingUnitsCount > 0;
        String availabilityNote = allWorkingUnitsExternal ? EXTERNAL_AVAILABILITY_NOTE : null;

        int availableUnitsCount;
        if (model.isBookingBlocked() || model.isArchived()) {
            availableUnitsCount = 0;
        } else if (hasAvailabilityWindow) {
            availableUnitsCount = (int) workingUnits.stream()
                    .filter(unit -> !occupiedUnitIds.contains(unit.getId()))
                    .count();
        } else {
            availableUnitsCount = totalWorkingUnits;
        }

        List<String> storageSectors = workingUnits.stream()
                .map(EquipmentUnitEntity::getStorageLocation)
                .map(EquipmentCatalogService::formatStorageSector)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();

        List<ModelRecommendationDto> recommendations = combineRecommendations(
                modelRecommendations, categoryRecommendations);

        return EquipmentModelDetailDto.from(
                model,
                limits.maxBookingDays(),
                limits.minAdvanceHours(),
                bookable,
                availabilityNote,
                totalWorkingUnits,
                availableUnitsCount,
                storageSectors,
                recommendations
        );
    }

    private static boolean isExternalUnit(EquipmentUnitEntity unit) {
        return unit.getOwnerInfo() == OwnerInfo.EXTERNAL
                || unit.getStorageLocation().getLocationType() == StorageLocationType.EXTERNAL_VENUE;
    }

    static String formatStorageSector(StorageLocationEntity location) {
        if (location == null) {
            return null;
        }
        List<String> parts = new ArrayList<>(3);
        String building = TextNormalizer.normalizeOptional(location.getBuilding());
        if (building != null) {
            parts.add(building);
        }
        String room = TextNormalizer.normalizeOptional(location.getRoom());
        if (room != null) {
            parts.add(location.getLocationType() == StorageLocationType.AUDITORIUM
                    ? "ауд. " + room
                    : room);
        }
        String sector = TextNormalizer.normalizeOptional(location.getSector());
        if (sector != null) {
            parts.add(sector);
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static List<ModelRecommendationDto> combineRecommendations(
            List<EquipmentRecommendationEntity> modelRecommendations,
            List<EquipmentRecommendationEntity> categoryRecommendations
    ) {
        if (modelRecommendations.isEmpty() && categoryRecommendations.isEmpty()) {
            return List.of();
        }
        List<ModelRecommendationDto> combined = new ArrayList<>(
                modelRecommendations.size() + categoryRecommendations.size());
        for (EquipmentRecommendationEntity rec : modelRecommendations) {
            combined.add(ModelRecommendationDto.from(rec));
        }
        for (EquipmentRecommendationEntity rec : categoryRecommendations) {
            combined.add(ModelRecommendationDto.from(rec));
        }
        combined.sort(RECOMMENDATION_ORDER);
        return combined;
    }
}
