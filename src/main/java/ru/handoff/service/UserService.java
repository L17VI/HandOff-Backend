package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.UserProfileDto;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.PasswordMarkers;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

/**
 * Loads authenticated user profile data and active time-bounded role grants.
 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final Clock clock;

    @Autowired
    public UserService(UserRepository userRepository, UserRoleRepository userRoleRepository) {
        this(userRepository, userRoleRepository, Clock.systemUTC());
    }

    UserService(UserRepository userRepository, UserRoleRepository userRoleRepository, Clock clock) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.userRoleRepository = Objects.requireNonNull(userRoleRepository, "userRoleRepository must not be null");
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
}
