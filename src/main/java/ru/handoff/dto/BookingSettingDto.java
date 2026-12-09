package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import ru.handoff.entity.BookingSettingEntity;
import ru.handoff.entity.SettingValueType;

import java.time.Instant;
import java.util.Objects;

/**
 * System booking setting response payload.
 */
public record BookingSettingDto(
        String settingKey,
        String settingValue,
        SettingValueType valueType,
        String description,
        Long updatedByUserId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant updatedAt
) {

    public static BookingSettingDto from(BookingSettingEntity entity) {
        Objects.requireNonNull(entity, "bookingSetting entity must not be null");
        return new BookingSettingDto(
                entity.getSettingKey(),
                entity.getSettingValue(),
                entity.getValueType(),
                entity.getDescription(),
                entity.getUpdatedByUserId(),
                entity.getUpdatedAt()
        );
    }
}
