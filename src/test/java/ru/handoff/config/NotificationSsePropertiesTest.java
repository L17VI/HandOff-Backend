package ru.handoff.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationSsePropertiesTest {

    @Test
    void shouldAcceptValidDefaultAndCustomValues() {
        NotificationSseProperties defaults = new NotificationSseProperties();
        assertThatNoException().isThrownBy(defaults::validate);
        assertThat(defaults.getTicketTtlSeconds()).isEqualTo(30L);
        assertThat(defaults.getEmitterTimeoutMs()).isEqualTo(300_000L);
        assertThat(defaults.getMaxConnectionsPerUser()).isEqualTo(5);

        NotificationSseProperties custom = new NotificationSseProperties();
        custom.setTicketTtlSeconds(60L);
        custom.setEmitterTimeoutMs(120_000L);
        custom.setMaxConnectionsPerUser(3);
        assertThatNoException().isThrownBy(custom::validate);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -30L})
    void shouldRejectNonPositiveTicketTtl(long invalidTtl) {
        NotificationSseProperties properties = new NotificationSseProperties();
        properties.setTicketTtlSeconds(invalidTtl);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.notifications.sse.ticket-ttl-seconds");
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -1000L})
    void shouldRejectNonPositiveEmitterTimeout(long invalidTimeout) {
        NotificationSseProperties properties = new NotificationSseProperties();
        properties.setEmitterTimeoutMs(invalidTimeout);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.notifications.sse.emitter-timeout-ms");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -5})
    void shouldRejectNonPositiveMaxConnectionsPerUser(int invalidMax) {
        NotificationSseProperties properties = new NotificationSseProperties();
        properties.setMaxConnectionsPerUser(invalidMax);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.notifications.sse.max-connections-per-user");
    }
}
