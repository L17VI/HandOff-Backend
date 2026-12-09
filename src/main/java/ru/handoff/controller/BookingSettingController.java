package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.BookingSettingDto;
import ru.handoff.dto.UpdateBookingSettingRequest;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.BookingSettingService;

import java.util.List;

/**
 * Endpoints for reading and updating system booking settings.
 */
@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
@Tag(name = "Settings", description = "Системные настройки бронирования")
public class BookingSettingController {

    private final BookingSettingService bookingSettingService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Получить список системных настроек",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<BookingSettingDto> getSettings() {
        return bookingSettingService.getAllSettings();
    }

    @PatchMapping("/{settingKey}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Обновить значение системной настройки",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public BookingSettingDto updateSetting(
            @PathVariable String settingKey,
            @Valid @RequestBody UpdateBookingSettingRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return bookingSettingService.updateSetting(settingKey, request, principal.id());
    }
}
