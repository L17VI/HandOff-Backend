package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import ru.handoff.config.JwtProperties;
import ru.handoff.config.PasswordResetProperties;
import ru.handoff.dto.ChangePasswordRequest;
import ru.handoff.dto.PasswordResetConfirmRequest;
import ru.handoff.dto.PasswordResetRequest;
import ru.handoff.dto.PasswordResetRequestedResponse;
import ru.handoff.dto.RefreshTokenRequest;
import ru.handoff.entity.PasswordResetTokenEntity;
import ru.handoff.entity.RefreshTokenEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.PasswordResetTokenRepository;
import ru.handoff.repository.RefreshTokenRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import ru.handoff.security.PasswordMarkers;
import ru.handoff.security.TokenHashSupport;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthAndPasswordServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-21T02:00:00Z");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private EmailNotificationService emailNotificationService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private PasswordResetProperties passwordResetProperties;
    private Clock fixedClock;
    private UserService userService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        passwordEncoder = new BCryptPasswordEncoder(4);

        JwtProperties jwtProperties = new JwtProperties();
        byte[] key = new byte[32];
        SECURE_RANDOM.nextBytes(key);
        jwtProperties.setSecret(Base64.getEncoder().encodeToString(key));
        jwtProperties.setAccessExpirationSeconds(900L);
        jwtProperties.setRefreshExpirationSeconds(604800L);
        jwtProperties.validate();
        jwtService = new JwtService(jwtProperties);

        passwordResetProperties = new PasswordResetProperties();
        passwordResetProperties.setTokenTtlSeconds(1800L);
        passwordResetProperties.setFrontendBaseUrl("http://localhost:5173");
        passwordResetProperties.validate();

        userService = new UserService(userRepository, userRoleRepository, passwordEncoder, refreshTokenRepository, fixedClock);
        authService = new AuthService(
                userRepository,
                refreshTokenRepository,
                passwordResetTokenRepository,
                passwordEncoder,
                jwtService,
                passwordResetProperties,
                emailNotificationService,
                fixedClock
        );
    }

    @Test
    void tokenHashSupportHashesMatchesAndGeneratesOpaqueTokens() {
        String token1 = TokenHashSupport.generateOpaqueToken();
        String token2 = TokenHashSupport.generateOpaqueToken();

        assertThat(token1).isNotBlank().isNotEqualTo(token2);
        String hash = TokenHashSupport.sha256Hex(token1);
        assertThat(hash).matches("^[0-9a-f]{64}$");
        assertThat(TokenHashSupport.matchesHash(token1, hash)).isTrue();
        assertThat(TokenHashSupport.matchesHash(token2, hash)).isFalse();
        assertThat(TokenHashSupport.matchesHash(null, hash)).isFalse();
        assertThat(TokenHashSupport.matchesHash(token1, "")).isFalse();
    }

    @Test
    void dtoAndEntityToStringMaskSensitiveValues() {
        String secret = "SuperSecretValue123!";
        assertThat(new ChangePasswordRequest(secret, "AnotherSecret456!").toString())
                .doesNotContain(secret)
                .doesNotContain("AnotherSecret456!");
        assertThat(new PasswordResetConfirmRequest(secret, "AnotherSecret456!").toString())
                .doesNotContain(secret)
                .doesNotContain("AnotherSecret456!");

        RefreshTokenEntity rt = new RefreshTokenEntity();
        rt.setId(1L);
        rt.setTokenJti("jti-123");
        rt.setTokenHash("a".repeat(64));
        assertThat(rt.toString()).doesNotContain("a".repeat(64));

        PasswordResetTokenEntity prt = new PasswordResetTokenEntity();
        prt.setId(2L);
        prt.setTokenHash("b".repeat(64));
        assertThat(prt.toString()).doesNotContain("b".repeat(64));

        JwtService.IssuedJwtToken issued = jwtService.issueRefreshToken(5L, "u@handoff.local");
        assertThat(issued.toString()).doesNotContain(issued.token());
    }

    @Test
    void changePasswordUpdatesHashAndRevokesRefreshTokens() {
        String oldPw = "Old-" + UUID.randomUUID();
        String newPw = "New-" + UUID.randomUUID();
        UserEntity user = buildUser(10L, "u@handoff.local", passwordEncoder.encode(oldPw), true);
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        userService.changePassword(10L, new ChangePasswordRequest(oldPw, newPw));

        assertThat(passwordEncoder.matches(newPw, user.getPasswordHash())).isTrue();
        verify(userRepository).save(user);
        verify(refreshTokenRepository).revokeAllActiveByUserId(10L, FIXED_NOW);
    }

    @Test
    void changePasswordRejectsInvalidStates() {
        String oldPw = "Old-" + UUID.randomUUID();
        String newPw = "New-" + UUID.randomUUID();

        when(userRepository.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> userService.changePassword(1L, new ChangePasswordRequest(oldPw, newPw)))
                .isInstanceOf(UnauthorizedException.class);

        UserEntity disabled = buildUser(2L, "d@handoff.local", PasswordMarkers.DISABLED_PASSWORD_HASH, true);
        when(userRepository.findById(2L)).thenReturn(Optional.of(disabled));
        assertThatThrownBy(() -> userService.changePassword(2L, new ChangePasswordRequest(oldPw, newPw)))
                .isInstanceOf(UnauthorizedException.class);

        UserEntity inactive = buildUser(3L, "i@handoff.local", passwordEncoder.encode(oldPw), false);
        when(userRepository.findById(3L)).thenReturn(Optional.of(inactive));
        assertThatThrownBy(() -> userService.changePassword(3L, new ChangePasswordRequest(oldPw, newPw)))
                .isInstanceOf(ForbiddenException.class);

        UserEntity active = buildUser(4L, "a@handoff.local", passwordEncoder.encode(oldPw), true);
        when(userRepository.findById(4L)).thenReturn(Optional.of(active));
        assertThatThrownBy(() -> userService.changePassword(4L, new ChangePasswordRequest("WrongPass1!", newPw)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> userService.changePassword(4L, new ChangePasswordRequest(oldPw, oldPw)))
                .isInstanceOf(BadRequestException.class);
        verify(refreshTokenRepository, never()).revokeAllActiveByUserId(anyLong(), any());
    }

    @Test
    void requestPasswordResetSendsEmailDirectlyWhenNoTransactionSyncAndHidesMissingOrInactiveUsers() {
        when(userRepository.findByEmailIgnoreCase("missing@handoff.local")).thenReturn(Optional.empty());
        PasswordResetRequestedResponse missingRes =
                authService.requestPasswordReset(new PasswordResetRequest("missing@handoff.local"));

        UserEntity inactive = buildUser(20L, "inactive@handoff.local", passwordEncoder.encode("Pw-123456"), false);
        when(userRepository.findByEmailIgnoreCase("inactive@handoff.local")).thenReturn(Optional.of(inactive));
        PasswordResetRequestedResponse inactiveRes =
                authService.requestPasswordReset(new PasswordResetRequest("inactive@handoff.local"));

        assertThat(missingRes.message()).isEqualTo(inactiveRes.message());
        verify(passwordResetTokenRepository, never()).save(any());
        verify(emailNotificationService, never()).sendPasswordResetEmail(any(), any(), any(), anyLong());

        UserEntity active = buildUser(21L, "active@handoff.local", passwordEncoder.encode("Pw-123456"), true);
        when(userRepository.findByEmailIgnoreCase("active@handoff.local")).thenReturn(Optional.of(active));
        when(userRepository.getReferenceById(21L)).thenReturn(active);

        PasswordResetRequestedResponse activeRes =
                authService.requestPasswordReset(new PasswordResetRequest("  active@handoff.local  "));

        assertThat(activeRes.message()).isEqualTo(missingRes.message());
        verify(passwordResetTokenRepository).markAllUnusedAsUsedByUserId(21L, FIXED_NOW);

        ArgumentCaptor<PasswordResetTokenEntity> entityCaptor = ArgumentCaptor.forClass(PasswordResetTokenEntity.class);
        verify(passwordResetTokenRepository).save(entityCaptor.capture());
        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailNotificationService).sendPasswordResetEmail(eq(21L), eq("active@handoff.local"), linkCaptor.capture(), eq(30L));

        String rawToken = linkCaptor.getValue().substring(linkCaptor.getValue().indexOf("token=") + 6);
        assertThat(entityCaptor.getValue().getTokenHash()).isEqualTo(TokenHashSupport.sha256Hex(rawToken));
        assertThat(entityCaptor.getValue().getExpiresAt()).isEqualTo(FIXED_NOW.plusSeconds(1800L));
    }

    @Test
    void requestPasswordResetUsesConfiguredHashRoutingFrontendPath() {
        passwordResetProperties.setFrontendPath("/#/reset-password");
        passwordResetProperties.validate();

        UserEntity active = buildUser(22L, "hash@handoff.local", passwordEncoder.encode("Pw-123456"), true);
        when(userRepository.findByEmailIgnoreCase("hash@handoff.local")).thenReturn(Optional.of(active));
        when(userRepository.getReferenceById(22L)).thenReturn(active);

        authService.requestPasswordReset(new PasswordResetRequest("hash@handoff.local"));

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailNotificationService).sendPasswordResetEmail(
                eq(22L), eq("hash@handoff.local"), linkCaptor.capture(), eq(30L));
        assertThat(linkCaptor.getValue()).startsWith("http://localhost:5173/#/reset-password?token=");
    }

    @Test
    void confirmPasswordResetValidatesTokenAndRevokesTokens() {
        String rawToken = TokenHashSupport.generateOpaqueToken();
        String hash = TokenHashSupport.sha256Hex(rawToken);
        UserEntity user = buildUser(30L, "reset@handoff.local", passwordEncoder.encode("OldPass123!"), true);

        PasswordResetTokenEntity tokenEntity = new PasswordResetTokenEntity();
        tokenEntity.setUser(user);
        tokenEntity.setTokenHash(hash);
        tokenEntity.setCreatedAt(FIXED_NOW.minusSeconds(60));
        tokenEntity.setExpiresAt(FIXED_NOW.plusSeconds(600));

        when(passwordResetTokenRepository.findByTokenHashForUpdate(hash)).thenReturn(Optional.of(tokenEntity));

        authService.confirmPasswordReset(new PasswordResetConfirmRequest(rawToken, "NewPass456!"));

        assertThat(tokenEntity.getUsedAt()).isEqualTo(FIXED_NOW);
        assertThat(passwordEncoder.matches("NewPass456!", user.getPasswordHash())).isTrue();
        verify(passwordResetTokenRepository).markAllUnusedAsUsedByUserId(30L, FIXED_NOW);
        verify(refreshTokenRepository).revokeAllActiveByUserId(30L, FIXED_NOW);
    }

    @Test
    void logoutRevokesMatchingActiveRefreshTokenIdempotently() {
        JwtService.IssuedJwtToken issued = jwtService.issueRefreshToken(40L, "logout@handoff.local");
        UserEntity user = buildUser(40L, "logout@handoff.local", passwordEncoder.encode("Pass12345!"), true);
        RefreshTokenEntity stored = new RefreshTokenEntity();
        stored.setUser(user);
        stored.setTokenJti(issued.tokenId());
        stored.setTokenHash(TokenHashSupport.sha256Hex(issued.token()));
        stored.setCreatedAt(issued.issuedAt());
        stored.setExpiresAt(issued.expiresAt());

        when(refreshTokenRepository.findByTokenJtiForUpdate(issued.tokenId())).thenReturn(Optional.of(stored));

        authService.logout(new RefreshTokenRequest(issued.token()));
        assertThat(stored.getRevokedAt()).isEqualTo(FIXED_NOW);
        verify(refreshTokenRepository).save(stored);

        // Second logout is idempotent and does not rewrite revokedAt.
        authService.logout(new RefreshTokenRequest(issued.token()));
        verify(refreshTokenRepository).save(stored);
    }

    private static UserEntity buildUser(Long id, String email, String passwordHash, boolean active) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setEmail(email);
        user.setPasswordHash(passwordHash);
        user.setFullName("Test User");
        user.setTrusted(false);
        user.setActive(active);
        return user;
    }
}
