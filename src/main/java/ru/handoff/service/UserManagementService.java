package ru.handoff.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.AssignUserRoleRequest;
import ru.handoff.dto.CreateUserRequest;
import ru.handoff.dto.UpdateUserRequest;
import ru.handoff.dto.UserManagementDto;
import ru.handoff.dto.UserRoleAssignmentDto;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.repository.UserSpecifications;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Administrative service for user lifecycle management and time-bounded role grants.
 * Never logs raw passwords, password hashes, or credentials.
 */
@Service
public class UserManagementService {

    private static final int MAX_EMAIL_LENGTH = 255;
    private static final int MAX_FULL_NAME_LENGTH = 255;
    private static final int MAX_PHONE_LENGTH = 150;
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_UTF8_BYTES = 72;
    private static final Pattern EMAIL_FORMAT_PATTERN =
            Pattern.compile("^[^\\s@]+@([^\\s@.,]+\\.)*[^\\s@.,]+$");
    private static final Sort ORDER_BY_ID_ASC = Sort.by(Sort.Direction.ASC, "id");

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final EventRepository eventRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Autowired
    public UserManagementService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserRoleRepository userRoleRepository,
            EventRepository eventRepository,
            PasswordEncoder passwordEncoder
    ) {
        this(userRepository, roleRepository, userRoleRepository, eventRepository, passwordEncoder, Clock.systemUTC());
    }

    UserManagementService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserRoleRepository userRoleRepository,
            EventRepository eventRepository,
            PasswordEncoder passwordEncoder,
            Clock clock
    ) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.roleRepository = Objects.requireNonNull(roleRepository, "roleRepository must not be null");
        this.userRoleRepository = Objects.requireNonNull(userRoleRepository, "userRoleRepository must not be null");
        this.eventRepository = Objects.requireNonNull(eventRepository, "eventRepository must not be null");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional(readOnly = true)
    public List<UserManagementDto> getUsers(
            RoleCode role,
            Boolean isTrusted,
            Boolean isActive,
            String search
    ) {
        Specification<UserEntity> spec =
                UserSpecifications.withFilters(role, isTrusted, isActive, search, clock.instant());
        List<UserEntity> users = userRepository.findAll(spec, ORDER_BY_ID_ASC);
        if (users.isEmpty()) {
            return List.of();
        }

        List<Long> userIds = users.stream().map(UserEntity::getId).toList();
        Map<Long, List<UserRoleEntity>> rolesByUserId = userRoleRepository.findAllByUserIdInOrderByIdAsc(userIds)
                .stream()
                .collect(Collectors.groupingBy(ur -> ur.getUser().getId()));

        return users.stream()
                .map(user -> UserManagementDto.from(user, rolesByUserId.getOrDefault(user.getId(), List.of())))
                .toList();
    }

    @Transactional
    public UserManagementDto createUser(CreateUserRequest request, Long assignedByUserId) {
        if (assignedByUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Objects.requireNonNull(request, "request must not be null");

        String normalizedEmail = normalizeAndValidateEmail(request.email());
        String rawPassword = validatePassword(request.password());
        String fullName = TextNormalizer.requireNonBlankBounded(request.fullName(), MAX_FULL_NAME_LENGTH, "Full name");
        String phoneOrTelegram = TextNormalizer.normalizeOptionalBounded(
                request.phoneOrTelegram(), MAX_PHONE_LENGTH, "Phone or Telegram");

        Instant validFrom = clock.instant();
        Instant validUntil = DateTimeInputParser.parseOptionalRangeEnd(request.validUntil(), "validUntil");
        validateRoleAssignment(request.roleCode(), request.eventId(), validFrom, validUntil);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("User with email '" + normalizedEmail + "' already exists");
        }

        RoleEntity role = roleRepository.findByCode(request.roleCode())
                .orElseThrow(() -> new ResourceNotFoundException("Role '" + request.roleCode() + "' was not found"));

        UserEntity user = new UserEntity();
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setFullName(fullName);
        user.setPhoneOrTelegram(phoneOrTelegram);
        user.setTrusted(Boolean.TRUE.equals(request.isTrusted()));
        user.setActive(true);
        user.setCreatedAt(validFrom);

        final UserEntity savedUser;
        try {
            savedUser = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("User with email '" + normalizedEmail + "' already exists");
        }

        UserRoleEntity roleGrant = buildRoleGrant(
                savedUser, role, request.eventId(), validFrom, validUntil, assignedByUserId);
        UserRoleEntity savedRole = userRoleRepository.saveAndFlush(roleGrant);
        return UserManagementDto.from(savedUser, List.of(savedRole));
    }

    @Transactional
    public UserManagementDto updateUser(Long id, UpdateUserRequest request, Long actorUserId) {
        if (actorUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        UserEntity user = findUserOrThrow(id);

        if (request.fullName() != null) {
            user.setFullName(TextNormalizer.requireNonBlankBounded(
                    request.fullName(), MAX_FULL_NAME_LENGTH, "Full name"));
        }
        if (request.phoneOrTelegram() != null) {
            user.setPhoneOrTelegram(TextNormalizer.normalizeOptionalBounded(
                    request.phoneOrTelegram(), MAX_PHONE_LENGTH, "Phone or Telegram"));
        }
        if (request.isTrusted() != null) {
            user.setTrusted(request.isTrusted());
        }
        if (request.isActive() != null) {
            if (id.equals(actorUserId) && Boolean.FALSE.equals(request.isActive())) {
                throw new ConflictException("Administrator cannot deactivate their own account");
            }
            user.setActive(request.isActive());
        }

        UserEntity savedUser = userRepository.saveAndFlush(user);
        List<UserRoleEntity> roles = userRoleRepository.findAllByUserIdOrderByIdAsc(savedUser.getId());
        return UserManagementDto.from(savedUser, roles);
    }

    @Transactional
    public UserRoleAssignmentDto assignRole(Long id, AssignUserRoleRequest request, Long assignedByUserId) {
        if (assignedByUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        UserEntity user = findUserOrThrow(id);

        Instant parsedValidFrom = DateTimeInputParser.parseOptionalRangeStart(request.validFrom(), "validFrom");
        Instant validFrom = parsedValidFrom != null ? parsedValidFrom : clock.instant();
        Instant validUntil = DateTimeInputParser.parseOptionalRangeEnd(request.validUntil(), "validUntil");

        validateRoleAssignment(request.roleCode(), request.eventId(), validFrom, validUntil);

        if (userRoleRepository.existsOverlappingRoleAssignment(
                user.getId(), request.roleCode(), request.eventId(), validFrom, validUntil)) {
            throw new ConflictException("User already has an overlapping assignment for this role");
        }

        RoleEntity role = roleRepository.findByCode(request.roleCode())
                .orElseThrow(() -> new ResourceNotFoundException("Role '" + request.roleCode() + "' was not found"));

        UserRoleEntity roleGrant = buildRoleGrant(
                user, role, request.eventId(), validFrom, validUntil, assignedByUserId);
        return UserRoleAssignmentDto.from(userRoleRepository.saveAndFlush(roleGrant));
    }

    @Transactional
    public void revokeRole(Long id, Long userRoleId, Long actorUserId) {
        if (actorUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(userRoleId, "userRoleId must not be null");

        UserRoleEntity assignment = userRoleRepository.findByIdWithUserAndRole(userRoleId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User role assignment with id " + userRoleId + " was not found"));

        if (!assignment.getUser().getId().equals(id)) {
            throw new ResourceNotFoundException(
                    "User role assignment with id " + userRoleId + " was not found");
        }
        if (id.equals(actorUserId) && assignment.getRole().getCode() == RoleCode.ADMIN) {
            throw new ConflictException("Administrator cannot revoke their own ADMIN role");
        }

        userRoleRepository.delete(assignment);
    }

    private UserEntity findUserOrThrow(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User with id " + id + " was not found"));
    }

    private void validateRoleAssignment(RoleCode roleCode, Long eventId, Instant validFrom, Instant validUntil) {
        if (roleCode == null) {
            throw new BadRequestException("Role code must not be null");
        }
        if (roleCode == RoleCode.EVENT_CURATOR) {
            if (eventId == null) {
                throw new BadRequestException("eventId is required for EVENT_CURATOR role");
            }
            if (validUntil == null) {
                throw new BadRequestException("validUntil is required for EVENT_CURATOR role");
            }
            if (!validUntil.isAfter(validFrom)) {
                throw new BadRequestException("validUntil must be after validFrom");
            }
            EventEntity event = eventRepository.findById(eventId)
                    .orElseThrow(() -> new ResourceNotFoundException("Event with id " + eventId + " was not found"));
            if (event.isArchived()) {
                throw new ConflictException(
                        "Cannot assign EVENT_CURATOR role to archived event with id " + eventId);
            }
            return;
        }
        if (eventId != null) {
            throw new BadRequestException("eventId must be null for global roles");
        }
        if (validUntil != null && !validUntil.isAfter(validFrom)) {
            throw new BadRequestException("validUntil must be after validFrom");
        }
    }

    private static UserRoleEntity buildRoleGrant(
            UserEntity user,
            RoleEntity role,
            Long eventId,
            Instant validFrom,
            Instant validUntil,
            Long assignedByUserId
    ) {
        UserRoleEntity userRole = new UserRoleEntity();
        userRole.setUser(user);
        userRole.setRole(role);
        userRole.setEventId(eventId);
        userRole.setValidFrom(validFrom);
        userRole.setValidUntil(validUntil);
        userRole.setAssignedById(assignedByUserId);
        return userRole;
    }

    private static String normalizeAndValidateEmail(String rawEmail) {
        String normalized = TextNormalizer.requireNonBlankBounded(rawEmail, MAX_EMAIL_LENGTH, "Email")
                .toLowerCase(Locale.ROOT);
        if (!EMAIL_FORMAT_PATTERN.matcher(normalized).matches()) {
            throw new BadRequestException("Email must be valid");
        }
        return normalized;
    }

    private static String validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BadRequestException("Password must not be blank");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new BadRequestException(
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_UTF8_BYTES) {
            throw new BadRequestException(
                    "Password must not exceed " + MAX_PASSWORD_UTF8_BYTES + " UTF-8 bytes");
        }
        return rawPassword;
    }
}
