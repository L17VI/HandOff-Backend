package ru.handoff.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorsPropertiesTest {

    @Test
    void shouldAllowEmptyOrExplicitOriginsAndNormalizeWhitespace() {
        CorsProperties empty = new CorsProperties();
        empty.validate();
        assertThat(empty.getNormalizedAllowedOrigins()).isEmpty();

        CorsProperties configured = new CorsProperties();
        configured.setAllowedOrigins(List.of(" http://localhost:5173 ", " ", "https://handoff.example.com"));
        configured.validate();
        assertThat(configured.getNormalizedAllowedOrigins())
                .containsExactly("http://localhost:5173", "https://handoff.example.com");
    }

    @Test
    void shouldRejectWildcardOrigin() {
        CorsProperties wildcard = new CorsProperties();
        wildcard.setAllowedOrigins(List.of("*"));

        assertThatThrownBy(wildcard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Wildcard '*' is not allowed");
    }
}
