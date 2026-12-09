package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.BookingSettingDto;
import ru.handoff.dto.UpdateBookingSettingRequest;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.TaskTypeRepository;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service managing system booking settings with strict server-side type and domain validation.
 */
@Service
public class BookingSettingService {

    private static final String TASK_TYPE_PRIORITY_ORDER_KEY = "task_type_priority_order";
    private static final String DAYS_KEY_SUFFIX = "_days";
    private static final int MAX_SETTING_VALUE_LENGTH = 255;

    private final BookingSettingRepository bookingSettingRepository;
    private final TaskTypeRepository taskTypeRepository;
    private final Clock clock;

    @Autowired
    public BookingSettingService(
            BookingSettingRepository bookingSettingRepository,
            TaskTypeRepository taskTypeRepository
    ) {
        this(bookingSettingRepository, taskTypeRepository, Clock.systemUTC());
    }

    BookingSettingService(
            BookingSettingRepository bookingSettingRepository,
            TaskTypeRepository taskTypeRepository,
            Clock clock
    ) {
        this.bookingSettingRepository = Objects.requireNonNull(
                bookingSettingRepository, "bookingSettingRepository must not be null");
        this.taskTypeRepository = Objects.requireNonNull(
                taskTypeRepository, "taskTypeRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional(readOnly = true)
    public List<BookingSettingDto> getAllSettings() {
        return bookingSettingRepository.findAllByOrderBySettingKeyAsc().stream()
                .map(BookingSettingDto::from)
                .toList();
    }

    @Transactional
    public BookingSettingDto updateSetting(
            String settingKey,
            UpdateBookingSettingRequest request,
            Long updatedByUserId
    ) {
        if (updatedByUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Objects.requireNonNull(request, "request must not be null");
        if (settingKey == null || settingKey.isBlank()) {
            throw new ResourceNotFoundException("Booking setting was not found");
        }

        BookingSettingEntity setting = bookingSettingRepository.findById(settingKey)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Booking setting '" + settingKey + "' was not found"));

        String normalizedValue = validateAndNormalizeValue(setting, request.settingValue());
        setting.setSettingValue(normalizedValue);
        setting.setUpdatedByUserId(updatedByUserId);
        setting.setUpdatedAt(clock.instant());

        return BookingSettingDto.from(bookingSettingRepository.save(setting));
    }

    private String validateAndNormalizeValue(BookingSettingEntity setting, String rawValue) {
        String trimmed = TextNormalizer.normalizeOptional(rawValue);
        if (trimmed == null) {
            throw new BadRequestException("Setting value must not be blank");
        }
        if (trimmed.length() > MAX_SETTING_VALUE_LENGTH) {
            throw new BadRequestException(
                    "Setting value must not exceed " + MAX_SETTING_VALUE_LENGTH + " characters");
        }

        return switch (setting.getValueType()) {
            case INT -> validateAndNormalizeInt(setting.getSettingKey(), trimmed);
            case BOOLEAN -> validateAndNormalizeBoolean(setting.getSettingKey(), trimmed);
            case STRING -> validateAndNormalizeString(setting.getSettingKey(), trimmed);
        };
    }

    private static String validateAndNormalizeInt(String key, String trimmed) {
        final int parsed;
        try {
            parsed = Integer.parseInt(trimmed);
        } catch (NumberFormatException ex) {
            throw new BadRequestException("Setting '" + key + "' must be a valid integer");
        }
        int minValue = key.endsWith(DAYS_KEY_SUFFIX) ? 1 : 0;
        if (parsed < minValue) {
            throw new BadRequestException("Setting '" + key + "' must be >= " + minValue);
        }
        return Integer.toString(parsed);
    }

    private static String validateAndNormalizeBoolean(String key, String trimmed) {
        String normalized = trimmed.toLowerCase(Locale.ROOT);
        if (!"true".equals(normalized) && !"false".equals(normalized)) {
            throw new BadRequestException("Setting '" + key + "' must be 'true' or 'false'");
        }
        return normalized;
    }

    private String validateAndNormalizeString(String key, String trimmed) {
        if (!TASK_TYPE_PRIORITY_ORDER_KEY.equals(key)) {
            return trimmed;
        }
        return validateAndNormalizeTaskTypePriorityOrder(trimmed);
    }

    private String validateAndNormalizeTaskTypePriorityOrder(String trimmed) {
        String[] parts = trimmed.split(",", -1);
        Map<String, String> knownCodesByUpper = taskTypeRepository.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(
                        taskType -> taskType.getCode().toUpperCase(Locale.ROOT),
                        TaskTypeEntity::getCode,
                        (first, second) -> first
                ));

        List<String> normalizedCodes = new ArrayList<>(parts.length);
        Set<String> seen = new HashSet<>();
        for (String part : parts) {
            String item = part.trim();
            if (item.isEmpty()) {
                throw new BadRequestException(
                        "Setting '" + TASK_TYPE_PRIORITY_ORDER_KEY + "' must not contain empty elements");
            }
            String canonicalCode = knownCodesByUpper.get(item.toUpperCase(Locale.ROOT));
            if (canonicalCode == null) {
                throw new BadRequestException(
                        "Unknown task type code '" + item + "' in '" + TASK_TYPE_PRIORITY_ORDER_KEY + "'");
            }
            if (!seen.add(canonicalCode)) {
                throw new BadRequestException(
                        "Duplicate task type code '" + canonicalCode + "' in '" + TASK_TYPE_PRIORITY_ORDER_KEY + "'");
            }
            normalizedCodes.add(canonicalCode);
        }
        String joined = String.join(",", normalizedCodes);
        if (joined.length() > MAX_SETTING_VALUE_LENGTH) {
            throw new BadRequestException(
                    "Setting value must not exceed " + MAX_SETTING_VALUE_LENGTH + " characters");
        }
        return joined;
    }
}
