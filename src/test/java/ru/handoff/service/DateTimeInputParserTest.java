package ru.handoff.service;

import org.junit.jupiter.api.Test;
import ru.handoff.exception.BadRequestException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DateTimeInputParserTest {

    @Test
    void shouldParseFullIso8601UtcAndOffsetTimestampsToUtcInstant() {
        assertThat(DateTimeInputParser.parseRequiredStartDate("2026-12-10T09:00:00Z", "startDate"))
                .isEqualTo(Instant.parse("2026-12-10T09:00:00Z"));
        assertThat(DateTimeInputParser.parseRequiredEndDate(" 2026-12-10T19:30:00+03:00 ", "endDate"))
                .isEqualTo(Instant.parse("2026-12-10T16:30:00Z"));
        assertThat(DateTimeInputParser.parseOptionalStartDate("2026-12-10T10:15:00Z", "freeFrom"))
                .isEqualTo(Instant.parse("2026-12-10T10:15:00Z"));
        assertThat(DateTimeInputParser.parseOptionalEndDate(" 2026-12-10T20:00:00+02:00 ", "freeTo"))
                .isEqualTo(Instant.parse("2026-12-10T18:00:00Z"));
        assertThat(DateTimeInputParser.parseOptionalRangeStart("2026-12-10T04:00:00-05:00", "dateFrom"))
                .isEqualTo(Instant.parse("2026-12-10T09:00:00Z"));
        assertThat(DateTimeInputParser.parseOptionalRangeEnd("2026-12-10T18:15:30.250Z", "dateTo"))
                .isEqualTo(Instant.parse("2026-12-10T18:15:30.250Z"));
    }

    @Test
    void shouldExpandCalendarDateOnlyUsingFieldSpecificUtcBoundaries() {
        assertThat(DateTimeInputParser.parseRequiredStartDate("2026-12-10", "startDate"))
                .isEqualTo(Instant.parse("2026-12-10T09:00:00Z"));
        assertThat(DateTimeInputParser.parseRequiredEndDate(" 2026-12-10 ", "endDate"))
                .isEqualTo(Instant.parse("2026-12-10T18:00:00Z"));
        assertThat(DateTimeInputParser.parseOptionalStartDate("2026-12-10", "freeFrom"))
                .isEqualTo(Instant.parse("2026-12-10T09:00:00Z"));
        assertThat(DateTimeInputParser.parseOptionalEndDate(" 2026-12-10 ", "freeTo"))
                .isEqualTo(Instant.parse("2026-12-10T18:00:00Z"));
        assertThat(DateTimeInputParser.parseOptionalRangeStart("2026-12-10", "dateFrom"))
                .isEqualTo(Instant.parse("2026-12-10T00:00:00Z"));
        assertThat(DateTimeInputParser.parseOptionalRangeEnd("2026-12-10", "dateTo"))
                .isEqualTo(Instant.parse("2026-12-10T23:59:59.999999Z"));
    }

    @Test
    void shouldHandleNullOrBlankInputsAccordingToRequiredness() {
        assertThat(DateTimeInputParser.parseOptionalStartDate(null, "freeFrom")).isNull();
        assertThat(DateTimeInputParser.parseOptionalStartDate("   ", "freeFrom")).isNull();
        assertThat(DateTimeInputParser.parseOptionalEndDate(null, "freeTo")).isNull();
        assertThat(DateTimeInputParser.parseOptionalEndDate("   ", "freeTo")).isNull();
        assertThat(DateTimeInputParser.parseOptionalRangeStart(null, "dateFrom")).isNull();
        assertThat(DateTimeInputParser.parseOptionalRangeEnd("   ", "dateTo")).isNull();

        assertThatThrownBy(() -> DateTimeInputParser.parseRequiredStartDate(null, "startDate"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> DateTimeInputParser.parseRequiredEndDate("   ", "endDate"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldRejectInvalidFormatsNonExistentDatesAndMissingTimezones() {
        for (String invalid : new String[]{
                "not-a-date",
                "2026/12/10",
                "2026-02-29",
                "2026-02-30",
                "2026-04-31",
                "2026-13-01",
                "2026-12-10T09:00:00",
                "2026-12-10 09:00:00Z",
                "2026-02-30T09:00:00Z",
                "2026-12-10T25:00:00Z",
                "+10000-01-01T00:00:00Z",
                "0000-01-01T00:00:00Z"
        }) {
            assertThatThrownBy(() -> DateTimeInputParser.parseRequiredStartDate(invalid, "startDate"))
                    .as("Expected BadRequestException for '%s'", invalid)
                    .isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> DateTimeInputParser.parseOptionalRangeStart(invalid, "dateFrom"))
                    .as("Expected BadRequestException for '%s'", invalid)
                    .isInstanceOf(BadRequestException.class);
        }
    }
}
