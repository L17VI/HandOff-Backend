package ru.handoff.service;

import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.repository.BookingSettingRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shared package-private helper computing effective booking day/hour limits
 * for equipment models without N+1 queries against {@code booking_settings}.
 */
final class EffectiveBookingLimitsResolver {

    static final String DEFAULT_MAX_BOOKING_DAYS_KEY = "default_max_booking_days";
    static final String DEFAULT_MIN_ADVANCE_HOURS_KEY = "default_min_advance_hours";
    static final String ADMIN_HOME_MIN_ADVANCE_HOURS_KEY = "admin_home_min_advance_hours";
    static final String UNIVERSITY_PASS_MAX_DAYS_KEY = "university_pass_max_days";
    static final String TASK_TYPE_PRIORITY_ORDER_KEY = "task_type_priority_order";
    static final String ALLOW_STUDENT_EXTENSIONS_KEY = "allow_student_extensions";
    static final int FALLBACK_MAX_BOOKING_DAYS = 14;
    static final int FALLBACK_MIN_ADVANCE_HOURS = 0;
    static final int FALLBACK_ADMIN_HOME_MIN_ADVANCE_HOURS = 24;
    static final int FALLBACK_UNIVERSITY_PASS_MAX_DAYS = 5;
    static final boolean FALLBACK_ALLOW_STUDENT_EXTENSIONS = true;
    static final List<String> FALLBACK_TASK_TYPE_PRIORITY_ORDER = List.of("EXHIBITION", "DEFENSE", "TEST");

    private static final List<String> ALL_RULE_SETTING_KEYS = List.of(
            DEFAULT_MAX_BOOKING_DAYS_KEY,
            DEFAULT_MIN_ADVANCE_HOURS_KEY,
            ADMIN_HOME_MIN_ADVANCE_HOURS_KEY,
            UNIVERSITY_PASS_MAX_DAYS_KEY
    );

    private EffectiveBookingLimitsResolver() {
    }

    static DefaultBookingLimits loadDefaultLimits(
            BookingSettingRepository bookingSettingRepository,
            Collection<EquipmentModelEntity> models
    ) {
        Objects.requireNonNull(bookingSettingRepository, "bookingSettingRepository must not be null");
        Objects.requireNonNull(models, "models must not be null");

        boolean needMaxDays = models.stream().anyMatch(m -> m.getMaxBookingDaysOverride() == null);
        boolean needMinHours = models.stream().anyMatch(m -> m.getMinAdvanceHoursOverride() == null);

        List<String> keysToLoad = new ArrayList<>(2);
        if (needMaxDays) {
            keysToLoad.add(DEFAULT_MAX_BOOKING_DAYS_KEY);
        }
        if (needMinHours) {
            keysToLoad.add(DEFAULT_MIN_ADVANCE_HOURS_KEY);
        }

        if (keysToLoad.isEmpty()) {
            return new DefaultBookingLimits(FALLBACK_MAX_BOOKING_DAYS, FALLBACK_MIN_ADVANCE_HOURS);
        }

        Map<String, BookingSettingEntity> settingsByKey = loadSettingsMap(bookingSettingRepository, keysToLoad);

        int defaultMaxDays = needMaxDays
                ? parseSettingInt(settingsByKey.get(DEFAULT_MAX_BOOKING_DAYS_KEY), FALLBACK_MAX_BOOKING_DAYS, 1)
                : FALLBACK_MAX_BOOKING_DAYS;
        int defaultMinHours = needMinHours
                ? parseSettingInt(settingsByKey.get(DEFAULT_MIN_ADVANCE_HOURS_KEY), FALLBACK_MIN_ADVANCE_HOURS, 0)
                : FALLBACK_MIN_ADVANCE_HOURS;

        return new DefaultBookingLimits(defaultMaxDays, defaultMinHours);
    }

    static BookingRuleSettings loadBookingRuleSettings(BookingSettingRepository bookingSettingRepository) {
        Objects.requireNonNull(bookingSettingRepository, "bookingSettingRepository must not be null");
        Map<String, BookingSettingEntity> settingsByKey =
                loadSettingsMap(bookingSettingRepository, ALL_RULE_SETTING_KEYS);

        int defaultMaxDays = parseSettingInt(
                settingsByKey.get(DEFAULT_MAX_BOOKING_DAYS_KEY), FALLBACK_MAX_BOOKING_DAYS, 1);
        int defaultMinHours = parseSettingInt(
                settingsByKey.get(DEFAULT_MIN_ADVANCE_HOURS_KEY), FALLBACK_MIN_ADVANCE_HOURS, 0);
        int adminHomeMinHours = parseSettingInt(
                settingsByKey.get(ADMIN_HOME_MIN_ADVANCE_HOURS_KEY), FALLBACK_ADMIN_HOME_MIN_ADVANCE_HOURS, 0);
        int universityPassMaxDays = parseSettingInt(
                settingsByKey.get(UNIVERSITY_PASS_MAX_DAYS_KEY), FALLBACK_UNIVERSITY_PASS_MAX_DAYS, 1);

        return new BookingRuleSettings(
                new DefaultBookingLimits(defaultMaxDays, defaultMinHours),
                adminHomeMinHours,
                universityPassMaxDays
        );
    }

    static List<String> loadTaskTypePriorityOrder(BookingSettingRepository bookingSettingRepository) {
        Objects.requireNonNull(bookingSettingRepository, "bookingSettingRepository must not be null");
        return bookingSettingRepository.findById(TASK_TYPE_PRIORITY_ORDER_KEY)
                .map(BookingSettingEntity::getSettingValue)
                .map(EffectiveBookingLimitsResolver::parseTaskTypePriorityOrder)
                .filter(list -> !list.isEmpty())
                .orElse(FALLBACK_TASK_TYPE_PRIORITY_ORDER);
    }

    static boolean isAllowStudentExtensions(BookingSettingRepository bookingSettingRepository) {
        Objects.requireNonNull(bookingSettingRepository, "bookingSettingRepository must not be null");
        return bookingSettingRepository.findById(ALLOW_STUDENT_EXTENSIONS_KEY)
                .map(BookingSettingEntity::getSettingValue)
                .map(EffectiveBookingLimitsResolver::parseStrictBoolean)
                .orElse(FALLBACK_ALLOW_STUDENT_EXTENSIONS);
    }

    private static Boolean parseStrictBoolean(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return Boolean.TRUE;
        }
        if ("false".equals(normalized)) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static List<String> parseTaskTypePriorityOrder(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return List.of();
        }
        String[] parts = rawValue.split(",");
        List<String> codes = new ArrayList<>(parts.length);
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                codes.add(trimmed.toUpperCase(Locale.ROOT));
            }
        }
        return List.copyOf(codes);
    }

    private static Map<String, BookingSettingEntity> loadSettingsMap(
            BookingSettingRepository bookingSettingRepository,
            List<String> keys
    ) {
        return bookingSettingRepository.findAllById(keys).stream()
                .collect(Collectors.toMap(
                        BookingSettingEntity::getSettingKey,
                        Function.identity(),
                        (first, second) -> first
                ));
    }

    static EffectiveLimits resolve(EquipmentModelEntity model, DefaultBookingLimits defaults) {
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(defaults, "defaults must not be null");
        int effectiveMaxDays = model.getMaxBookingDaysOverride() != null
                ? model.getMaxBookingDaysOverride()
                : defaults.maxBookingDays();
        int effectiveMinHours = model.getMinAdvanceHoursOverride() != null
                ? model.getMinAdvanceHoursOverride()
                : defaults.minAdvanceHours();
        return new EffectiveLimits(effectiveMaxDays, effectiveMinHours);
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

    record DefaultBookingLimits(int maxBookingDays, int minAdvanceHours) {
    }

    record EffectiveLimits(int maxBookingDays, int minAdvanceHours) {
    }

    record BookingRuleSettings(
            DefaultBookingLimits defaultLimits,
            int adminHomeMinAdvanceHours,
            int universityPassMaxDays
    ) {
    }
}
