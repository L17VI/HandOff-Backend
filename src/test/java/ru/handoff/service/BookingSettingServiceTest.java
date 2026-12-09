package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.BookingSettingDto;
import ru.handoff.dto.UpdateBookingSettingRequest;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.SettingValueType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.BookingSettingRepository;
import ru.handoff.repository.TaskTypeRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingSettingServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-09T03:00:00Z");

    @Mock
    private BookingSettingRepository bookingSettingRepository;

    @Mock
    private TaskTypeRepository taskTypeRepository;

    private BookingSettingService service;

    @BeforeEach
    void setUp() {
        service = new BookingSettingService(
                bookingSettingRepository,
                taskTypeRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void updateSettingShouldValidateAndNormalizeIntBooleanAndPriorityOrder() {
        BookingSettingEntity daysSetting = setting("default_max_booking_days", "14", SettingValueType.INT);
        BookingSettingEntity hoursSetting = setting("default_min_advance_hours", "0", SettingValueType.INT);
        BookingSettingEntity boolSetting = setting("allow_student_extensions", "true", SettingValueType.BOOLEAN);
        BookingSettingEntity prioritySetting = setting(
                "task_type_priority_order", "EXHIBITION,DEFENSE,TEST", SettingValueType.STRING);

        when(bookingSettingRepository.findById("default_max_booking_days")).thenReturn(Optional.of(daysSetting));
        when(bookingSettingRepository.findById("default_min_advance_hours")).thenReturn(Optional.of(hoursSetting));
        when(bookingSettingRepository.findById("allow_student_extensions")).thenReturn(Optional.of(boolSetting));
        when(bookingSettingRepository.findById("task_type_priority_order")).thenReturn(Optional.of(prioritySetting));
        when(bookingSettingRepository.save(any(BookingSettingEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(taskTypeRepository.findAllByOrderByIdAsc()).thenReturn(List.of(
                taskType("EXHIBITION"),
                taskType("DEFENSE"),
                taskType("TEST")
        ));

        BookingSettingDto updatedDays = service.updateSetting(
                "default_max_booking_days", new UpdateBookingSettingRequest("  021 "), 42L);
        assertThat(updatedDays.settingValue()).isEqualTo("21");
        assertThat(updatedDays.updatedByUserId()).isEqualTo(42L);
        assertThat(updatedDays.updatedAt()).isEqualTo(FIXED_NOW);

        BookingSettingDto updatedHours = service.updateSetting(
                "default_min_advance_hours", new UpdateBookingSettingRequest("0"), 42L);
        assertThat(updatedHours.settingValue()).isEqualTo("0");

        BookingSettingDto updatedBool = service.updateSetting(
                "allow_student_extensions", new UpdateBookingSettingRequest(" FALSE "), 42L);
        assertThat(updatedBool.settingValue()).isEqualTo("false");

        BookingSettingDto updatedPriority = service.updateSetting(
                "task_type_priority_order", new UpdateBookingSettingRequest(" defense , EXHIBITION "), 42L);
        assertThat(updatedPriority.settingValue()).isEqualTo("DEFENSE,EXHIBITION");
    }

    @Test
    void updateSettingShouldRejectInvalidValuesMissingKeyAndMissingPrincipal() {
        assertThatThrownBy(() -> service.updateSetting(
                "default_max_booking_days", new UpdateBookingSettingRequest("14"), null))
                .isInstanceOf(UnauthorizedException.class);

        when(bookingSettingRepository.findById("missing_key")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateSetting(
                "missing_key", new UpdateBookingSettingRequest("14"), 1L))
                .isInstanceOf(ResourceNotFoundException.class);

        BookingSettingEntity daysSetting = setting("default_max_booking_days", "14", SettingValueType.INT);
        BookingSettingEntity hoursSetting = setting("default_min_advance_hours", "0", SettingValueType.INT);
        BookingSettingEntity boolSetting = setting("allow_student_extensions", "true", SettingValueType.BOOLEAN);
        BookingSettingEntity prioritySetting = setting(
                "task_type_priority_order", "EXHIBITION,DEFENSE,TEST", SettingValueType.STRING);

        when(bookingSettingRepository.findById("default_max_booking_days")).thenReturn(Optional.of(daysSetting));
        when(bookingSettingRepository.findById("default_min_advance_hours")).thenReturn(Optional.of(hoursSetting));
        when(bookingSettingRepository.findById("allow_student_extensions")).thenReturn(Optional.of(boolSetting));
        when(bookingSettingRepository.findById("task_type_priority_order")).thenReturn(Optional.of(prioritySetting));
        when(taskTypeRepository.findAllByOrderByIdAsc()).thenReturn(List.of(
                taskType("EXHIBITION"),
                taskType("DEFENSE"),
                taskType("TEST")
        ));

        for (String badDaysValue : List.of("0", "-1", "abc", "12.5", "   ", "2147483648")) {
            assertThatThrownBy(() -> service.updateSetting(
                    "default_max_booking_days", new UpdateBookingSettingRequest(badDaysValue), 1L))
                    .isInstanceOf(BadRequestException.class);
        }

        assertThatThrownBy(() -> service.updateSetting(
                "default_min_advance_hours", new UpdateBookingSettingRequest("-1"), 1L))
                .isInstanceOf(BadRequestException.class);

        for (String badBoolValue : List.of("yes", "1", "0", "no", "true1")) {
            assertThatThrownBy(() -> service.updateSetting(
                    "allow_student_extensions", new UpdateBookingSettingRequest(badBoolValue), 1L))
                    .isInstanceOf(BadRequestException.class);
        }

        for (String badOrder : List.of(
                "EXHIBITION,UNKNOWN",
                "EXHIBITION,,TEST",
                ",EXHIBITION",
                "EXHIBITION,",
                "EXHIBITION, ,TEST",
                "EXHIBITION,EXHIBITION",
                "EXHIBITION,exhibition"
        )) {
            assertThatThrownBy(() -> service.updateSetting(
                    "task_type_priority_order", new UpdateBookingSettingRequest(badOrder), 1L))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    private static BookingSettingEntity setting(String key, String value, SettingValueType type) {
        BookingSettingEntity entity = new BookingSettingEntity();
        entity.setSettingKey(key);
        entity.setSettingValue(value);
        entity.setValueType(type);
        entity.setUpdatedAt(FIXED_NOW.minusSeconds(60));
        return entity;
    }

    private static TaskTypeEntity taskType(String code) {
        TaskTypeEntity entity = new TaskTypeEntity();
        entity.setCode(code);
        entity.setName(code);
        return entity;
    }
}
