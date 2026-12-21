package ru.handoff.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordResetPropertiesTest {

    @Test
    void validatesAndTrimsValidConfiguration() {
        PasswordResetProperties props = new PasswordResetProperties();
        props.setTokenTtlSeconds(1800L);
        props.setFrontendBaseUrl("  https://handoff.example.com  ");

        props.validate();

        assertThat(props.getFrontendBaseUrl()).isEqualTo("https://handoff.example.com");
        assertThat(props.getFrontendPath()).isEqualTo("/reset-password");

        props.setFrontendPath("  /#/reset-password  ");
        props.validate();
        assertThat(props.getFrontendPath()).isEqualTo("/#/reset-password");
    }

    @Test
    void rejectsNonPositiveTtl() {
        PasswordResetProperties zero = new PasswordResetProperties();
        zero.setTokenTtlSeconds(0L);
        assertThatThrownBy(zero::validate).isInstanceOf(IllegalStateException.class);

        PasswordResetProperties negative = new PasswordResetProperties();
        negative.setTokenTtlSeconds(-10L);
        assertThatThrownBy(negative::validate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsInvalidFrontendBaseUrls() {
        String[] invalidUrls = {
                null,
                "",
                "   ",
                "ftp://handoff.example.com",
                "handoff.example.com",
                "http://localhost:5173/",
                "https://handoff.example.com\r\nX-Evil: 1",
                "https://handoff.example.com\n"
        };

        for (String url : invalidUrls) {
            PasswordResetProperties props = new PasswordResetProperties();
            props.setTokenTtlSeconds(1800L);
            props.setFrontendBaseUrl(url);
            assertThatThrownBy(props::validate)
                    .as("Expected failure for frontendBaseUrl=%s", url)
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void rejectsInvalidFrontendPaths() {
        String[] invalidPaths = {
                null,
                "",
                "   ",
                "reset-password",
                "/reset-password/",
                "/",
                "/reset-password?x=1",
                "/reset-password\r\nX-Evil: 1",
                "/reset-password\n"
        };

        for (String path : invalidPaths) {
            PasswordResetProperties props = new PasswordResetProperties();
            props.setTokenTtlSeconds(1800L);
            props.setFrontendBaseUrl("https://handoff.example.com");
            props.setFrontendPath(path);
            assertThatThrownBy(props::validate)
                    .as("Expected failure for frontendPath=%s", path)
                    .isInstanceOf(IllegalStateException.class);
        }
    }
}
