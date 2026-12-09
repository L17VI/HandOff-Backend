package ru.handoff.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.UpdateBookingSettingRequest;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.service.BookingSettingService;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BookingSettingControllerTest {

    @Mock
    private BookingSettingService bookingSettingService;

    @Test
    void updateSettingShouldRejectNullPrincipalWithUnauthorizedException() {
        BookingSettingController controller = new BookingSettingController(bookingSettingService);

        assertThatThrownBy(() -> controller.updateSetting(
                "default_max_booking_days",
                new UpdateBookingSettingRequest("21"),
                null
        )).isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(bookingSettingService);
    }
}
