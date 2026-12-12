package ru.handoff.service;

import ru.handoff.exception.BadRequestException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Strict parser for ISO 8601 UTC/offset timestamps and calendar dates ({@code YYYY-MM-DD}).
 * Calendar dates expand to explicit UTC boundary times depending on the field role.
 */
public final class DateTimeInputParser {

    static final LocalTime DEFAULT_WORKDAY_START = LocalTime.of(9, 0);
    static final LocalTime DEFAULT_WORKDAY_END = LocalTime.of(18, 0);
    static final LocalTime RANGE_START_TIME = LocalTime.MIDNIGHT;
    // PostgreSQL TIMESTAMPTZ stores microseconds; .999999999 rounds up to 00:00:00 of the next day.
    static final LocalTime RANGE_END_TIME = LocalTime.of(23, 59, 59, 999_999_000);

    private static final int MIN_SUPPORTED_YEAR = 1;
    private static final int MAX_SUPPORTED_YEAR = 9999;

    private static final Pattern DATE_ONLY_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final DateTimeFormatter STRICT_ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE
            .withChronology(IsoChronology.INSTANCE)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter STRICT_ISO_OFFSET_DATE_TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .withChronology(IsoChronology.INSTANCE)
            .withResolverStyle(ResolverStyle.STRICT);

    private DateTimeInputParser() {
    }

    public static Instant parseRequiredStartDate(String raw, String fieldName) {
        return parseRequired(raw, DEFAULT_WORKDAY_START, fieldName);
    }

    public static Instant parseRequiredEndDate(String raw, String fieldName) {
        return parseRequired(raw, DEFAULT_WORKDAY_END, fieldName);
    }

    public static Instant parseOptionalStartDate(String raw, String paramName) {
        return parseOptional(raw, DEFAULT_WORKDAY_START, paramName);
    }

    public static Instant parseOptionalEndDate(String raw, String paramName) {
        return parseOptional(raw, DEFAULT_WORKDAY_END, paramName);
    }

    public static Instant parseOptionalRangeStart(String raw, String paramName) {
        return parseOptional(raw, RANGE_START_TIME, paramName);
    }

    public static Instant parseOptionalRangeEnd(String raw, String paramName) {
        return parseOptional(raw, RANGE_END_TIME, paramName);
    }

    private static Instant parseRequired(String raw, LocalTime dateOnlyTime, String fieldName) {
        Objects.requireNonNull(dateOnlyTime, "dateOnlyTime must not be null");
        String normalized = TextNormalizer.normalizeOptional(raw);
        if (normalized == null) {
            throw new BadRequestException(fieldName + " must not be blank");
        }
        return parseNormalized(normalized, dateOnlyTime, fieldName);
    }

    private static Instant parseOptional(String raw, LocalTime dateOnlyTime, String paramName) {
        Objects.requireNonNull(dateOnlyTime, "dateOnlyTime must not be null");
        String normalized = TextNormalizer.normalizeOptional(raw);
        if (normalized == null) {
            return null;
        }
        return parseNormalized(normalized, dateOnlyTime, paramName);
    }

    private static Instant parseNormalized(String normalized, LocalTime dateOnlyTime, String fieldName) {
        if (DATE_ONLY_PATTERN.matcher(normalized).matches()) {
            try {
                LocalDate date = LocalDate.parse(normalized, STRICT_ISO_DATE);
                validateYear(date.getYear(), fieldName);
                return date.atTime(dateOnlyTime).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException ex) {
                throw invalidFormat(fieldName);
            }
        }
        try {
            OffsetDateTime offsetDateTime = OffsetDateTime.parse(normalized, STRICT_ISO_OFFSET_DATE_TIME);
            validateYear(offsetDateTime.getYear(), fieldName);
            return offsetDateTime.toInstant();
        } catch (DateTimeParseException ex) {
            throw invalidFormat(fieldName);
        }
    }

    private static void validateYear(int year, String fieldName) {
        if (year < MIN_SUPPORTED_YEAR || year > MAX_SUPPORTED_YEAR) {
            throw new BadRequestException(
                    fieldName + " year must be between " + MIN_SUPPORTED_YEAR + " and " + MAX_SUPPORTED_YEAR);
        }
    }

    private static BadRequestException invalidFormat(String fieldName) {
        return new BadRequestException(
                fieldName + " must be a valid ISO 8601 date-time with timezone offset or YYYY-MM-DD date");
    }
}
