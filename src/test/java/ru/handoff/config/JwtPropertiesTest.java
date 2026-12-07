package ru.handoff.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtPropertiesTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JwtPropertiesTestConfig.class);

    @Test
    void shouldFailWhenSecretIsNullOrBlank() {
        JwtProperties nullSecret = new JwtProperties();
        assertThatThrownBy(nullSecret::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must be configured");

        JwtProperties blankSecret = new JwtProperties();
        blankSecret.setSecret("   ");
        assertThatThrownBy(blankSecret::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-blank");
    }

    @ParameterizedTest
    @ValueSource(strings = {"changeme", "change_me", "secret", "dev-only-change-me", "CHANGEME", "Secret"})
    void shouldFailWhenSecretIsWeakPlaceholder(String weakSecret) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(weakSecret);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT secret (app.jwt.secret / JWT_SECRET) must not use a weak placeholder value");
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 24, 31})
    void shouldFailWhenBase64SecretIsShorterThan32Bytes(int byteLength) {
        String shortBase64Secret = generateRandomBase64Secret(byteLength);
        JwtProperties properties = new JwtProperties();
        properties.setSecret(shortBase64Secret);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(shortBase64Secret));
    }

    @Test
    void shouldFailWhenUtf8SecretIsShorterThan32Bytes() {
        String shortUtf8Secret = "utf8-key-" + generateRandomHex(10); // 19 bytes (< 32)
        JwtProperties properties = new JwtProperties();
        properties.setSecret(shortUtf8Secret);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(shortUtf8Secret));
    }

    @ParameterizedTest
    @ValueSource(ints = {32, 48, 64})
    void shouldSucceedWhenBase64SecretIsAtLeast32Bytes(int byteLength) {
        String validSecret = generateRandomBase64Secret(byteLength);
        JwtProperties properties = new JwtProperties();
        properties.setSecret(validSecret);

        properties.validate();

        assertThat(properties.resolveSigningKeyBytes()).hasSize(byteLength);
    }

    @Test
    void shouldSucceedWhenUtf8SecretIsAtLeast32Bytes() {
        String validUtf8Secret = "utf8-signing-key-" + generateRandomHex(24);
        JwtProperties properties = new JwtProperties();
        properties.setSecret(validUtf8Secret);

        properties.validate();

        assertThat(properties.resolveSigningKeyBytes().length).isGreaterThanOrEqualTo(32);
    }

    @Test
    void shouldFailContextStartupWhenSecretIsMissingOrWeak() {
        contextRunner.run(context -> assertThat(context).hasFailed());

        contextRunner
                .withPropertyValues("app.jwt.secret=")
                .run(context -> assertThat(context).hasFailed());

        contextRunner
                .withPropertyValues("app.jwt.secret=" + generateRandomBase64Secret(24))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldStartContextWhenSecretIsValid() {
        String validSecret = generateRandomBase64Secret(32);
        contextRunner
                .withPropertyValues("app.jwt.secret=" + validSecret)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    JwtProperties bound = context.getBean(JwtProperties.class);
                    assertThat(bound.getAccessExpirationSeconds()).isEqualTo(900L);
                    assertThat(bound.getRefreshExpirationSeconds()).isEqualTo(604800L);
                });
    }

    private static String generateRandomBase64Secret(int byteLength) {
        byte[] bytes = new byte[byteLength];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static String generateRandomHex(int byteLength) {
        byte[] bytes = new byte[byteLength];
        SECURE_RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(byteLength * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @EnableConfigurationProperties(JwtProperties.class)
    static class JwtPropertiesTestConfig {
    }
}
