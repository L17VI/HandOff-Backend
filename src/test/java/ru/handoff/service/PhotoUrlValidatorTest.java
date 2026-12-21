package ru.handoff.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.handoff.exception.BadRequestException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoUrlValidatorTest {

    @Test
    void shouldNormalizeBlankAndNullToNull() {
        assertThat(PhotoUrlValidator.normalizeAndValidate(null)).isNull();
        assertThat(PhotoUrlValidator.normalizeAndValidate("")).isNull();
        assertThat(PhotoUrlValidator.normalizeAndValidate("   ")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://cdn.example.com/equipment/epson.jpg",
            "  https://cdn.example.com/equipment/epson.jpg  ",
            "http://localhost:9000/assets/projector.png?v=1",
            "HTTPS://cdn.example.com/img.jpg",
            "https://example.com",
            "https://example.com/a..b.jpg",
            "equipment/epson-eb-685w/main.jpg",
            "/equipment/epson-eb-685w/main.jpg",
            "equipment/img..v2.png",
            "/api/v1/files/photos/550e8400-e29b-41d4-a716-446655440000.jpg",
            "/api/v1/files/photos/550e8400-e29b-41d4-a716-446655440000.png",
            "/api/v1/files/photos/550e8400-e29b-41d4-a716-446655440000.webp"
    })
    void shouldAcceptSafeHttpsHttpAndRelativeAssetUrls(String input) {
        String normalized = PhotoUrlValidator.normalizeAndValidate(input);
        assertThat(normalized).isEqualTo(input.trim());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JaVaScRiPt:alert(1)",
            "  javascript:alert(1)",
            "javascript://comment%0aalert(1)",
            "vbscript:msgbox(1)",
            "data:text/html,<script>alert(1)</script>",
            "data:image/svg+xml;base64,PHN2Zz4=",
            "file:///etc/passwd",
            "blob:https://example.com/123",
            "ftp://example.com/a.jpg",
            "https:a.jpg",
            "http:a.jpg",
            "C:/Windows/system.ini",
            "equipment/foo:bar.jpg",
            "//evil.com/x.jpg",
            "///evil.com/x.jpg",
            "../a.jpg",
            "equipment/../a.jpg",
            "/equipment/..",
            "https://example.com/../secret.jpg",
            "equipment/%2e%2e/a.jpg",
            "equipment/..%2fa.jpg",
            "equipment/<script>.jpg",
            "equipment/a>b.jpg",
            "equipment/a\"b.jpg",
            "equipment/a'b.jpg",
            "equipment/a`b.jpg",
            "equipment\\a.jpg",
            "https://user@evil.com/a.jpg",
            "https://@evil.com/a.jpg",
            "https:///a.jpg",
            "https://example.com/a b.jpg",
            "equipment/my photo.jpg",
            "/",
            ".",
            "./",
            "\t",
            "\n",
            "https://example.com/a.jpg\n",
            "https://example.com/a.jpg\r",
            "\thttps://example.com/a.jpg",
            "equipment/a\0.jpg"
    })
    void shouldRejectXssSchemesTraversalControlCharsAndMalformedUrls(String unsafeUrl) {
        assertThatThrownBy(() -> PhotoUrlValidator.normalizeAndValidate(unsafeUrl))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldRejectUrlExceeding500Characters() {
        String overMax = "https://example.com/" + "a".repeat(481);
        assertThat(overMax).hasSize(501);
        assertThatThrownBy(() -> PhotoUrlValidator.normalizeAndValidate(overMax))
                .isInstanceOf(BadRequestException.class);

        String exactMax = "https://example.com/" + "a".repeat(480);
        assertThat(exactMax).hasSize(500);
        assertThat(PhotoUrlValidator.normalizeAndValidate(exactMax)).isEqualTo(exactMax);
    }
}
