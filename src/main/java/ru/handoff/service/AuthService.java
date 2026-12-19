package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.AuthTokensResponse;
import ru.handoff.dto.LoginRequest;
import ru.handoff.dto.RefreshTokenRequest;
import ru.handoff.entity.UserEntity;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.UserRepository;
import ru.handoff.security.JwtClaims;
import ru.handoff.security.JwtService;
import ru.handoff.security.PasswordMarkers;

import java.util.Objects;
import java.util.UUID;

/**
 * Handles credential login and JWT refresh flows without leaking account existence or credentials.
 */
@Slf4j
@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";
    private static final String BCRYPT_PREFIX = "$2";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyPasswordHash;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
        this.jwtService = Objects.requireNonNull(jwtService, "jwtService must not be null");
        // Precompute an ephemeral dummy BCrypt hash to equalize timing when no user/hash is found.
        this.dummyPasswordHash = this.passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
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

    @Transactional(readOnly = true)
    public AuthTokensResponse refresh(RefreshTokenRequest request) {
        JwtClaims claims = jwtService.parseRefreshToken(request.refreshToken());
        UserEntity user = userRepository.findById(claims.userId()).orElse(null);

        if (user == null || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            log.warn("Auth refresh failed: reason=invalid_refresh_token, userId={}", claims.userId());
            throw new UnauthorizedException("Invalid refresh token");
        }
        if (!user.isActive()) {
            log.warn("Auth refresh failed: reason=inactive_account, userId={}", user.getId());
            throw new ForbiddenException("User account is inactive");
        }

        log.info("Auth refresh succeeded: userId={}", user.getId());
        return issueTokenPair(user);
    }

    private AuthTokensResponse issueTokenPair(UserEntity user) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getEmail());
        String refreshToken = jwtService.generateRefreshToken(user.getId(), user.getEmail());
        return AuthTokensResponse.of(accessToken, refreshToken, jwtService.getAccessExpirationSeconds());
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
