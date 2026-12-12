package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.CreateEquipmentModelRequest;
import ru.handoff.dto.EquipmentModelDto;
import ru.handoff.dto.UpdateEquipmentModelRequest;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.TaskTypeRepository;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Administrative service managing equipment model catalog cards, JSONB specs,
 * allowed task types, and effective booking limit calculations.
 */
@Service
public class EquipmentModelService {

    static final String DEFAULT_MAX_BOOKING_DAYS_KEY = "default_max_booking_days";
    static final String DEFAULT_MIN_ADVANCE_HOURS_KEY = "default_min_advance_hours";
    static final int FALLBACK_MAX_BOOKING_DAYS = 14;
    static final int FALLBACK_MIN_ADVANCE_HOURS = 0;

    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_BRAND_LENGTH = 100;
    private static final int MAX_MODEL_LENGTH = 150;

    private final EquipmentModelRepository equipmentModelRepository;
    private final EquipmentCategoryRepository equipmentCategoryRepository;
    private final TaskTypeRepository taskTypeRepository;
    private final BookingSettingRepository bookingSettingRepository;
    private final ObjectMapper objectMapper;

    @Autowired
    public EquipmentModelService(
            EquipmentModelRepository equipmentModelRepository,
            EquipmentCategoryRepository equipmentCategoryRepository,
            TaskTypeRepository taskTypeRepository,
            BookingSettingRepository bookingSettingRepository,
            ObjectMapper objectMapper
    ) {
        this.equipmentModelRepository = Objects.requireNonNull(
                equipmentModelRepository, "equipmentModelRepository must not be null");
        this.equipmentCategoryRepository = Objects.requireNonNull(
                equipmentCategoryRepository, "equipmentCategoryRepository must not be null");
        this.taskTypeRepository = Objects.requireNonNull(
                taskTypeRepository, "taskTypeRepository must not be null");
        this.bookingSettingRepository = Objects.requireNonNull(
                bookingSettingRepository, "bookingSettingRepository must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Transactional
    public EquipmentModelDto createEquipmentModel(CreateEquipmentModelRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        NormalizedModelInput input = normalizeAndValidateCommon(EquipmentModelCommand.from(request));
        EquipmentCategoryEntity category = findCategoryOrThrow(input.categoryId());
        Set<TaskTypeEntity> allowedTaskTypes = resolveAllowedTaskTypes(input.allowedTaskTypeIds());

        EquipmentModelEntity entity = new EquipmentModelEntity();
        applyNormalizedInput(entity, input, category, allowedTaskTypes);
        entity.setBookingBlocked(false);
        entity.setBlockReason(null);

        EquipmentModelEntity saved = equipmentModelRepository.saveAndFlush(entity);
        return toDto(saved);
    }

    @Transactional
    public EquipmentModelDto updateEquipmentModel(Long id, UpdateEquipmentModelRequest request) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        NormalizedModelInput input = normalizeAndValidateCommon(EquipmentModelCommand.from(request));
        if (request.isBookingBlocked() == null) {
            throw new BadRequestException("isBookingBlocked must not be null");
        }
        boolean blocked = request.isBookingBlocked();
        String blockReason = null;
        if (blocked) {
            blockReason = TextNormalizer.normalizeOptional(request.blockReason());
            if (blockReason == null) {
                throw new BadRequestException("blockReason must not be blank when isBookingBlocked is true");
            }
        }

        EquipmentModelEntity entity = equipmentModelRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Equipment model with id " + id + " was not found"));
        EquipmentCategoryEntity category = findCategoryOrThrow(input.categoryId());
        Set<TaskTypeEntity> allowedTaskTypes = resolveAllowedTaskTypes(input.allowedTaskTypeIds());

        applyNormalizedInput(entity, input, category, allowedTaskTypes);
        entity.setBookingBlocked(blocked);
        entity.setBlockReason(blockReason);

        EquipmentModelEntity saved = equipmentModelRepository.saveAndFlush(entity);
        return toDto(saved);
    }

    private NormalizedModelInput normalizeAndValidateCommon(EquipmentModelCommand command) {
        String name = TextNormalizer.requireNonBlankBounded(command.name(), MAX_NAME_LENGTH, "Name");
        String brand = TextNormalizer.normalizeOptionalBounded(command.brand(), MAX_BRAND_LENGTH, "Brand");
        String model = TextNormalizer.normalizeOptionalBounded(command.model(), MAX_MODEL_LENGTH, "Model");

        if (command.categoryId() == null || command.categoryId() <= 0) {
            throw new BadRequestException("categoryId must be a positive number");
        }
        String photoUrl = PhotoUrlValidator.normalizeAndValidate(command.photoUrl());
        Map<String, Object> specs = SpecsValidator.validateAndNormalize(command.specs(), objectMapper);

        Integer maxDays = command.maxBookingDaysOverride();
        if (maxDays != null && maxDays < 1) {
            throw new BadRequestException("maxBookingDaysOverride must be at least 1");
        }
        Integer minHours = command.minAdvanceHoursOverride();
        if (minHours != null && minHours < 0) {
            throw new BadRequestException("minAdvanceHoursOverride must be at least 0");
        }

        Set<Long> taskTypeIds = normalizeAllowedTaskTypeIds(command.allowedTaskTypeIds());

        return new NormalizedModelInput(
                name,
                brand,
                model,
                command.categoryId(),
                photoUrl,
                specs,
                maxDays,
                minHours,
                taskTypeIds
        );
    }

    private static Set<Long> normalizeAllowedTaskTypeIds(List<Long> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long taskTypeId : rawIds) {
            if (taskTypeId == null || taskTypeId <= 0) {
                throw new BadRequestException("allowedTaskTypeIds must contain only positive non-null IDs");
            }
            if (!uniqueIds.add(taskTypeId)) {
                throw new BadRequestException("allowedTaskTypeIds must not contain duplicate ID: " + taskTypeId);
            }
        }
        return uniqueIds;
    }

    private EquipmentCategoryEntity findCategoryOrThrow(Long categoryId) {
        return equipmentCategoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment category with id " + categoryId + " was not found"));
    }

    private Set<TaskTypeEntity> resolveAllowedTaskTypes(Set<Long> requestedIds) {
        if (requestedIds.isEmpty()) {
            return new LinkedHashSet<>();
        }
        Map<Long, TaskTypeEntity> foundById = taskTypeRepository.findAllById(requestedIds).stream()
                .collect(Collectors.toMap(TaskTypeEntity::getId, Function.identity()));

        Set<TaskTypeEntity> resolved = new LinkedHashSet<>();
        for (Long requestedId : requestedIds) {
            TaskTypeEntity taskType = foundById.get(requestedId);
            if (taskType == null) {
                throw new ResourceNotFoundException("Task type with id " + requestedId + " was not found");
            }
            resolved.add(taskType);
        }
        return resolved;
    }

    private static void applyNormalizedInput(
            EquipmentModelEntity entity,
            NormalizedModelInput input,
            EquipmentCategoryEntity category,
            Set<TaskTypeEntity> allowedTaskTypes
    ) {
        entity.setName(input.name());
        entity.setBrand(input.brand());
        entity.setModel(input.model());
        entity.setCategory(category);
        entity.setPhotoUrl(input.photoUrl());
        entity.setSpecs(input.specs());
        entity.setMaxBookingDaysOverride(input.maxBookingDaysOverride());
        entity.setMinAdvanceHoursOverride(input.minAdvanceHoursOverride());
        entity.getAllowedTaskTypes().clear();
        entity.getAllowedTaskTypes().addAll(allowedTaskTypes);
    }

    private EquipmentModelDto toDto(EquipmentModelEntity entity) {
        Integer maxDaysOverride = entity.getMaxBookingDaysOverride();
        Integer minHoursOverride = entity.getMinAdvanceHoursOverride();

        List<String> keysToLoad = new ArrayList<>(2);
        if (maxDaysOverride == null) {
            keysToLoad.add(DEFAULT_MAX_BOOKING_DAYS_KEY);
        }
        if (minHoursOverride == null) {
            keysToLoad.add(DEFAULT_MIN_ADVANCE_HOURS_KEY);
        }

        Map<String, BookingSettingEntity> settingsByKey = Map.of();
        if (!keysToLoad.isEmpty()) {
            settingsByKey = bookingSettingRepository.findAllById(keysToLoad).stream()
                    .collect(Collectors.toMap(
                            BookingSettingEntity::getSettingKey,
                            Function.identity(),
                            (first, second) -> first
                    ));
        }

        int effectiveMaxBookingDays = maxDaysOverride != null
                ? maxDaysOverride
                : parseSettingInt(
                        settingsByKey.get(DEFAULT_MAX_BOOKING_DAYS_KEY),
                        FALLBACK_MAX_BOOKING_DAYS,
                        1);
        int effectiveMinAdvanceHours = minHoursOverride != null
                ? minHoursOverride
                : parseSettingInt(
                        settingsByKey.get(DEFAULT_MIN_ADVANCE_HOURS_KEY),
                        FALLBACK_MIN_ADVANCE_HOURS,
                        0);

        return EquipmentModelDto.from(entity, effectiveMaxBookingDays, effectiveMinAdvanceHours);
    }

    private static int parseSettingInt(BookingSettingEntity setting, int fallback, int minValid) {
        if (setting == null || setting.getSettingValue() == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(setting.getSettingValue().trim());
            return parsed >= minValid ? parsed : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private record EquipmentModelCommand(
            String name,
            String brand,
            String model,
            Long categoryId,
            String photoUrl,
            Map<String, Object> specs,
            Integer maxBookingDaysOverride,
            Integer minAdvanceHoursOverride,
            List<Long> allowedTaskTypeIds
    ) {
        static EquipmentModelCommand from(CreateEquipmentModelRequest req) {
            return new EquipmentModelCommand(
                    req.name(),
                    req.brand(),
                    req.model(),
                    req.categoryId(),
                    req.photoUrl(),
                    req.specs(),
                    req.maxBookingDaysOverride(),
                    req.minAdvanceHoursOverride(),
                    req.allowedTaskTypeIds()
            );
        }

        static EquipmentModelCommand from(UpdateEquipmentModelRequest req) {
            return new EquipmentModelCommand(
                    req.name(),
                    req.brand(),
                    req.model(),
                    req.categoryId(),
                    req.photoUrl(),
                    req.specs(),
                    req.maxBookingDaysOverride(),
                    req.minAdvanceHoursOverride(),
                    req.allowedTaskTypeIds()
            );
        }
    }

    private record NormalizedModelInput(
            String name,
            String brand,
            String model,
            Long categoryId,
            String photoUrl,
            Map<String, Object> specs,
            Integer maxBookingDaysOverride,
            Integer minAdvanceHoursOverride,
            Set<Long> allowedTaskTypeIds
    ) {
    }
}
