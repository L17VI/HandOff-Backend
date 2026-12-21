package ru.handoff.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.ChangePasswordRequest;
import ru.handoff.dto.UserProfileDto;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.RefreshTokenRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.PasswordMarkers;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/**
 * Loads authenticated user profile data, active time-bounded role grants, and handles self-service password change.
 */
@Slf4j
@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenRepository refreshTokenRepository;
    private final Clock clock;

    @Autowired
    public UserService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            PasswordEncoder passwordEncoder,
            RefreshTokenRepository refreshTokenRepository
    ) {
        this(userRepository, userRoleRepository, passwordEncoder, refreshTokenRepository, Clock.systemUTC());
    }

    UserService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            PasswordEncoder passwordEncoder,
            RefreshTokenRepository refreshTokenRepository,
            Clock clock
    ) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.userRoleRepository = Objects.requireNonNull(userRoleRepository, "userRoleRepository must not be null");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
        this.refreshTokenRepository = Objects.requireNonNull(
                refreshTokenRepository, "refreshTokenRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional(readOnly = true)
    public UserProfileDto getCurrentUserProfile(Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User account was not found"));

        if (PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            throw new UnauthorizedException("Authentication is invalid for this account");
        }
        if (!user.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }

        List<UserRoleEntity> activeRoles = userRoleRepository.findActiveUserRoles(user.getId(), clock.instant());
        return UserProfileDto.from(user, activeRoles);
    }

    /**
     * Changes the authenticated user's own password and revokes all active refresh tokens.
     */
    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication is invalid for this account"));

        if (PasswordMarkers.isDisabledPasswordHash(user.getPasswordHash())) {
            throw new UnauthorizedException("Authentication is invalid for this account");
        }
        if (!user.isActive()) {
            throw new ForbiddenException("User account is inactive");
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("New password must differ from current password");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllActiveByUserId(user.getId(), clock.instant());
        log.info("User password changed: userId={}", user.getId());
    }
}
