package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.handoff.config.PasswordResetProperties;
import ru.handoff.dto.AuthTokensResponse;
import ru.handoff.dto.LoginRequest;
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
import ru.handoff.security.JwtClaims;
import ru.handoff.security.JwtService;
import ru.handoff.security.PasswordMarkers;
import ru.handoff.security.TokenHashSupport;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Handles credential login, refresh token rotation/revocation, logout, and password reset flows
 * without leaking account existence, tokens, or credentials.
 */
@Slf4j
@Service
public class AuthService {

    static final String PASSWORD_RESET_REQUESTED_MESSAGE =
            "If an active account with this email exists, password reset instructions have been sent.";

    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";
    private static final String INVALID_RESET_TOKEN_MESSAGE = "Invalid or expired password reset token";
    private static final String BCRYPT_PREFIX = "$2";

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final PasswordResetProperties passwordResetProperties;
    private final EmailNotificationService emailNotificationService;
    private final Clock clock;
    private final String dummyPasswordHash;

    @Autowired
    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            PasswordResetProperties passwordResetProperties,
            EmailNotificationService emailNotificationService
    ) {
        this(
                userRepository,
                refreshTokenRepository,
                passwordResetTokenRepository,
                passwordEncoder,
                jwtService,
                passwordResetProperties,
                emailNotificationService,
                Clock.systemUTC()
        );
    }

    AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            PasswordResetProperties passwordResetProperties,
            EmailNotificationService emailNotificationService,
            Clock clock
    ) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.refreshTokenRepository = Objects.requireNonNull(
                refreshTokenRepository, "refreshTokenRepository must not be null");
        this.passwordResetTokenRepository = Objects.requireNonNull(
                passwordResetTokenRepository, "passwordResetTokenRepository must not be null");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
        this.jwtService = Objects.requireNonNull(jwtService, "jwtService must not be null");
        this.passwordResetProperties = Objects.requireNonNull(
                passwordResetProperties, "passwordResetProperties must not be null");
        this.emailNotificationService = Objects.requireNonNull(
                emailNotificationService, "emailNotificationService must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        // Precompute an ephemeral dummy BCrypt hash to equalize timing when no user/hash is found.
        this.dummyPasswordHash = this.passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public AuthTokensResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim();
        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);

        // Verify password before checking isActive so attackers cannot enumerate inactive accounts.
        if (user == null) {
            verifyDummyPassword(request.password());
            log.warn("Auth login failed: reason=invalid_credentials");
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }
        if (!isPasswordValid(request.password(), user.getPasswordHash())) {
            log.warn("Auth login failed: reason=invalid_credentials, userId={}", user.getId());
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }
        if (!user.isActive()) {
            log.warn("Auth login failed: reason=inactive_account, userId={}", user.getId());
            throw new ForbiddenException("User account is inactive");
        }

        log.info("Auth login succeeded: userId={}", user.getId());
        return issueTokenPair(user);
    }

    @Transactional
    public AuthTokensResponse refresh(RefreshTokenRequest request) {
        JwtClaims claims = jwtService.parseRefreshToken(request.refreshToken());
        Instant now = clock.instant();

        RefreshTokenEntity storedToken = refreshTokenRepository
                .findByTokenJtiForUpdate(claims.tokenId())
                .orElse(null);
        if (storedToken == null
                || storedToken.getUser() == null
                || !claims.userId().equals(storedToken.getUser().getId())
                || !TokenHashSupport.matchesHash(request.refreshToken(), storedToken.getTokenHash())
                || storedToken.getRevokedAt() != null
                || !storedToken.getExpiresAt().isAfter(now)) {
            log.warn("Auth refresh failed: reason=revoked_or_unknown_refresh_token, userId={}", claims.userId());
            throw new UnauthorizedException("Invalid refresh token");
        }

        UserEntity user = userRepository.findById(claims.userId()).orElse(null);
        if (user == null || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            log.warn("Auth refresh failed: reason=invalid_refresh_token, userId={}", claims.userId());
            throw new UnauthorizedException("Invalid refresh token");
        }
        if (!user.isActive()) {
            log.warn("Auth refresh failed: reason=inactive_account, userId={}", user.getId());
            throw new ForbiddenException("User account is inactive");
        }

        // Rotate: revoke the presented refresh token before issuing a replacement pair.
        storedToken.setRevokedAt(now);
        refreshTokenRepository.save(storedToken);

        log.info("Auth refresh succeeded: userId={}", user.getId());
        return issueTokenPair(user);
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        JwtClaims claims = jwtService.parseRefreshToken(request.refreshToken());
        RefreshTokenEntity storedToken = refreshTokenRepository
                .findByTokenJtiForUpdate(claims.tokenId())
                .orElse(null);

        if (storedToken != null
                && storedToken.getUser() != null
                && claims.userId().equals(storedToken.getUser().getId())
                && TokenHashSupport.matchesHash(request.refreshToken(), storedToken.getTokenHash())
                && storedToken.getRevokedAt() == null) {
            storedToken.setRevokedAt(clock.instant());
            refreshTokenRepository.save(storedToken);
        }

        log.info("Auth logout succeeded: userId={}", claims.userId());
    }

    @Transactional
    public PasswordResetRequestedResponse requestPasswordReset(PasswordResetRequest request) {
        String normalizedEmail = request.email().trim();
        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);

        // Return the exact same response for unknown, inactive, or disabled accounts to prevent enumeration.
        if (user == null || !user.isActive() || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            return new PasswordResetRequestedResponse(PASSWORD_RESET_REQUESTED_MESSAGE);
        }

        Instant now = clock.instant();
        Long userId = user.getId();
        String userEmail = user.getEmail();

        passwordResetTokenRepository.markAllUnusedAsUsedByUserId(userId, now);

        String rawToken = TokenHashSupport.generateOpaqueToken();
        PasswordResetTokenEntity resetToken = new PasswordResetTokenEntity();
        resetToken.setUser(userRepository.getReferenceById(userId));
        resetToken.setTokenHash(TokenHashSupport.sha256Hex(rawToken));
        resetToken.setCreatedAt(now);
        resetToken.setExpiresAt(now.plusSeconds(passwordResetProperties.getTokenTtlSeconds()));
        resetToken.setUsedAt(null);
        passwordResetTokenRepository.save(resetToken);

        String resetLink = passwordResetProperties.getFrontendBaseUrl()
                + passwordResetProperties.getFrontendPath()
                + "?token=" + rawToken;
        long ttlMinutes = Math.max(1L, (passwordResetProperties.getTokenTtlSeconds() + 59L) / 60L);
        schedulePasswordResetEmailAfterCommit(userId, userEmail, resetLink, ttlMinutes);

        log.info("Password reset requested: userId={}", userId);
        return new PasswordResetRequestedResponse(PASSWORD_RESET_REQUESTED_MESSAGE);
    }

    @Transactional
    public void confirmPasswordReset(PasswordResetConfirmRequest request) {
        String tokenHash = TokenHashSupport.sha256Hex(request.token().trim());
        Instant now = clock.instant();

        PasswordResetTokenEntity resetToken = passwordResetTokenRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);
        if (resetToken == null
                || resetToken.getUsedAt() != null
                || !resetToken.getExpiresAt().isAfter(now)) {
            throw new BadRequestException(INVALID_RESET_TOKEN_MESSAGE);
        }

        UserEntity user = resetToken.getUser();
        if (user == null
                || !user.isActive()
                || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            throw new BadRequestException(INVALID_RESET_TOKEN_MESSAGE);
        }

        Long userId = user.getId();
        resetToken.setUsedAt(now);
        passwordResetTokenRepository.save(resetToken);

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        passwordResetTokenRepository.markAllUnusedAsUsedByUserId(userId, now);
        refreshTokenRepository.revokeAllActiveByUserId(userId, now);

        log.info("Password reset confirmed: userId={}", userId);
    }

    private AuthTokensResponse issueTokenPair(UserEntity user) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getEmail());
        JwtService.IssuedJwtToken issuedRefresh = jwtService.issueRefreshToken(user.getId(), user.getEmail());

        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setUser(user);
        entity.setTokenJti(issuedRefresh.tokenId());
        entity.setTokenHash(TokenHashSupport.sha256Hex(issuedRefresh.token()));
        entity.setCreatedAt(issuedRefresh.issuedAt());
        entity.setExpiresAt(issuedRefresh.expiresAt());
        entity.setRevokedAt(null);
        refreshTokenRepository.save(entity);

        return AuthTokensResponse.of(accessToken, issuedRefresh.token(), jwtService.getAccessExpirationSeconds());
    }

    private void schedulePasswordResetEmailAfterCommit(
            Long recipientUserId,
            String recipientEmail,
            String resetLink,
            long ttlMinutes
    ) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emailNotificationService.sendPasswordResetEmail(
                            recipientUserId, recipientEmail, resetLink, ttlMinutes);
                }
            });
            return;
        }
        emailNotificationService.sendPasswordResetEmail(recipientUserId, recipientEmail, resetLink, ttlMinutes);
    }

    private boolean isPasswordValid(String rawPassword, String storedHash) {
        if (storedHash == null
                || PasswordMarkers.isDisabledPasswordHash(storedHash)
                || !storedHash.startsWith(BCRYPT_PREFIX)) {
            verifyDummyPassword(rawPassword);
            return false;
        }
        return passwordEncoder.matches(rawPassword, storedHash);
    }

    private void verifyDummyPassword(String rawPassword) {
        if (dummyPasswordHash != null) {
            passwordEncoder.matches(rawPassword, dummyPasswordHash);
        }
    }
}
