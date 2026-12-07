package ru.handoff.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.handoff.config.JwtProperties;
import ru.handoff.exception.InvalidJwtTokenException;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Instant FIXED_NOW = Instant.parse("2026-12-07T10:00:00Z");

    private JwtProperties jwtProperties;
    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtProperties = createProperties(generateRandomBase64Secret(), 900L, 604800L);
        jwtService = new JwtService(jwtProperties, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void shouldGenerateAndParseAccessToken() {
        String token = jwtService.generateAccessToken(7L, "ivanov@dvfu.ru");

        JwtClaims claims = jwtService.parseAccessToken(token);

        assertThat(claims.userId()).isEqualTo(7L);
        assertThat(claims.email()).isEqualTo("ivanov@dvfu.ru");
        assertThat(claims.tokenType()).isEqualTo(JwtTokenType.ACCESS);
        assertThat(claims.tokenId()).isNotBlank();
        assertThat(claims.issuedAt()).isEqualTo(FIXED_NOW);
        assertThat(claims.expiresAt()).isEqualTo(FIXED_NOW.plusSeconds(900L));
    }

    @Test
    void shouldGenerateAndParseRefreshToken() {
        String token = jwtService.generateRefreshToken(42L, "curator@dvfu.ru");

        JwtClaims claims = jwtService.parseRefreshToken(token);

        assertThat(claims.userId()).isEqualTo(42L);
        assertThat(claims.email()).isEqualTo("curator@dvfu.ru");
        assertThat(claims.tokenType()).isEqualTo(JwtTokenType.REFRESH);
        assertThat(claims.tokenId()).isNotBlank();
        assertThat(claims.issuedAt()).isEqualTo(FIXED_NOW);
        assertThat(claims.expiresAt()).isEqualTo(FIXED_NOW.plusSeconds(604800L));
    }

    @Test
    void shouldRejectRefreshTokenWhenAccessExpectedAndViceVersa() {
        String accessToken = jwtService.generateAccessToken(7L, "ivanov@dvfu.ru");
        String refreshToken = jwtService.generateRefreshToken(7L, "ivanov@dvfu.ru");

        assertThatThrownBy(() -> jwtService.parseAccessToken(refreshToken))
                .isInstanceOf(InvalidJwtTokenException.class)
                .hasMessageContaining("token type");

        assertThatThrownBy(() -> jwtService.parseRefreshToken(accessToken))
                .isInstanceOf(InvalidJwtTokenException.class)
                .hasMessageContaining("token type");
    }

    @Test
    void shouldRejectTamperedOrForeignSignedToken() {
        String accessToken = jwtService.generateAccessToken(7L, "ivanov@dvfu.ru");
        String[] parts = accessToken.split("\\.");
        assertThat(parts).hasSize(3);

        char tamperedChar = parts[2].charAt(0) == 'a' ? 'b' : 'a';
        String tamperedToken = parts[0] + "." + parts[1] + "." + tamperedChar + parts[2].substring(1);

        assertThatThrownBy(() -> jwtService.parseAccessToken(tamperedToken))
                .isInstanceOf(InvalidJwtTokenException.class);

        JwtService otherKeyService = new JwtService(
                createProperties(generateRandomBase64Secret(), 900L, 604800L),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        String foreignToken = otherKeyService.generateAccessToken(7L, "ivanov@dvfu.ru");

        assertThatThrownBy(() -> jwtService.parseAccessToken(foreignToken))
                .isInstanceOf(InvalidJwtTokenException.class);
    }

    @Test
    void shouldRejectExpiredToken() {
        String accessToken = jwtService.generateAccessToken(7L, "ivanov@dvfu.ru");

        JwtService futureClockService = new JwtService(
                jwtProperties,
                Clock.fixed(FIXED_NOW.plusSeconds(901L), ZoneOffset.UTC)
        );

        assertThatThrownBy(() -> futureClockService.parseAccessToken(accessToken))
                .isInstanceOf(InvalidJwtTokenException.class);
    }

    @Test
    void shouldRejectBlankOrMalformedToken() {
        assertThatThrownBy(() -> jwtService.parseAccessToken(null))
                .isInstanceOf(InvalidJwtTokenException.class);
        assertThatThrownBy(() -> jwtService.parseAccessToken("   "))
                .isInstanceOf(InvalidJwtTokenException.class);
        assertThatThrownBy(() -> jwtService.parseAccessToken("not.a.jwt"))
                .isInstanceOf(InvalidJwtTokenException.class);
    }

    private static JwtProperties createProperties(String secret, long accessTtl, long refreshTtl) {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setAccessExpirationSeconds(accessTtl);
        props.setRefreshExpirationSeconds(refreshTtl);
        props.validate();
        return props;
    }

    private static String generateRandomBase64Secret() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
