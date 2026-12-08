package ru.handoff.service;

import lombok.RequiredArgsConstructor;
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

/**
 * Handles credential login and JWT refresh flows without leaking account existence or credentials.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";
    private static final String BCRYPT_PREFIX = "$2";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional(readOnly = true)
    public AuthTokensResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim();
        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);

        // Verify password before checking isActive so attackers cannot enumerate inactive accounts.
        if (user == null || !isPasswordValid(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }
        if (!user.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }

        return issueTokenPair(user);
    }

    @Transactional(readOnly = true)
    public AuthTokensResponse refresh(RefreshTokenRequest request) {
        JwtClaims claims = jwtService.parseRefreshToken(request.refreshToken());
        UserEntity user = userRepository.findById(claims.userId()).orElse(null);

        if (user == null || PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid refresh token");
        }
        if (!user.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }

        return issueTokenPair(user);
    }

    private AuthTokensResponse issueTokenPair(UserEntity user) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getEmail());
        String refreshToken = jwtService.generateRefreshToken(user.getId(), user.getEmail());
        return AuthTokensResponse.of(accessToken, refreshToken, jwtService.getAccessExpirationSeconds());
    }

    private boolean isPasswordValid(String rawPassword, String storedHash) {
        if (storedHash == null || PasswordMarkers.isDisabledPasswordHash(storedHash)) {
            return false;
        }
        if (!storedHash.startsWith(BCRYPT_PREFIX)) {
            return false;
        }
        return passwordEncoder.matches(rawPassword, storedHash);
    }
}
