package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserManagementServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final Sort EXPECTED_SORT = Sort.by(Sort.Direction.ASC, "id");

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private UserManagementService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        service = new UserManagementService(
                userRepository,
                roleRepository,
                userRoleRepository,
                eventRepository,
                passwordEncoder,
                fixedClock
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void getUsersShouldReturnEmptyWithoutBatchRoleQueryWhenNoUsersMatch() {
        when(userRepository.findAll(any(Specification.class), eq(EXPECTED_SORT))).thenReturn(List.of());

        List<UserManagementDto> result = service.getUsers(RoleCode.STUDENT, true, true, "ivan");

        assertThat(result).isEmpty();
        verifyNoInteractions(userRoleRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getUsersShouldBatchLoadAndGroupRolesInOrder() {
        UserEntity user1 = buildUser(10L, "u1@handoff.local");
        UserEntity user2 = buildUser(20L, "u2@handoff.local");
        RoleEntity studentRole = buildRole(1L, RoleCode.STUDENT);
        RoleEntity curatorRole = buildRole(2L, RoleCode.CURATOR);

        UserRoleEntity grant1 = buildRoleGrant(100L, user1, studentRole, null, FIXED_NOW, null, 1L);
        UserRoleEntity grant2 = buildRoleGrant(101L, user1, curatorRole, null, FIXED_NOW, null, 1L);

        when(userRepository.findAll(any(Specification.class), eq(EXPECTED_SORT)))
                .thenReturn(List.of(user1, user2));
        when(userRoleRepository.findAllByUserIdInOrderByIdAsc(List.of(10L, 20L)))
                .thenReturn(List.of(grant1, grant2));

        List<UserManagementDto> result = service.getUsers(null, null, null, null);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).id()).isEqualTo(10L);
        assertThat(result.get(0).roles()).extracting(UserRoleAssignmentDto::id).containsExactly(100L, 101L);
        assertThat(result.get(1).id()).isEqualTo(20L);
        assertThat(result.get(1).roles()).isEmpty();
    }

    @Test
    void createUserShouldNormalizeFieldsEncodePasswordAssignPrimaryRoleAndHandleRaceConflict() {
        String rawPassword = generatePassword();
        RoleEntity studentRole = buildRole(4L, RoleCode.STUDENT);
        when(userRepository.existsByEmailIgnoreCase("new.user@handoff.local")).thenReturn(false);
        when(roleRepository.findByCode(RoleCode.STUDENT)).thenReturn(Optional.of(studentRole));
        when(passwordEncoder.encode(rawPassword)).thenReturn("$2a$10$encodedHashPlaceholder");
        when(userRepository.saveAndFlush(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity entity = invocation.getArgument(0);
            entity.setId(77L);
            return entity;
        });
        when(userRoleRepository.saveAndFlush(any(UserRoleEntity.class))).thenAnswer(invocation -> {
            UserRoleEntity grant = invocation.getArgument(0);
            grant.setId(501L);
            return grant;
        });

        UserManagementDto created = service.createUser(new CreateUserRequest(
                "  New.User@Handoff.Local  ",
                rawPassword,
                "  Иванов Иван  ",
                "   ",
                null,
                RoleCode.STUDENT,
                null,
                null
        ), 1L);

        assertThat(created.id()).isEqualTo(77L);
        assertThat(created.email()).isEqualTo("new.user@handoff.local");
        assertThat(created.fullName()).isEqualTo("Иванов Иван");
        assertThat(created.phoneOrTelegram()).isNull();
        assertThat(created.isTrusted()).isFalse();
        assertThat(created.isActive()).isTrue();
        assertThat(created.createdAt()).isEqualTo(FIXED_NOW);
        assertThat(created.roles()).hasSize(1);
        assertThat(created.roles().getFirst().id()).isEqualTo(501L);
        assertThat(created.roles().getFirst().code()).isEqualTo(RoleCode.STUDENT);
        assertThat(created.roles().getFirst().assignedById()).isEqualTo(1L);
        assertThat(created.roles().getFirst().validFrom()).isEqualTo(FIXED_NOW);
        assertThat(created.roles().getFirst().validUntil()).isNull();
        verify(passwordEncoder).encode(rawPassword);

        // Concurrent unique constraint violation maps to ConflictException
        when(userRepository.saveAndFlush(any(UserEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate email"));
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "New.User@Handoff.Local",
                rawPassword,
                "Иванов Иван",
                null,
                true,
                RoleCode.STUDENT,
                null,
                null
        ), 1L)).isInstanceOf(ConflictException.class);
    }

    @Test
    void createUserShouldValidateInputsPasswordsAndRoleConstraints() {
        String validPassword = generatePassword();

        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.STUDENT, null, null
        ), null)).isInstanceOf(UnauthorizedException.class);

        // Invalid email format
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "not-an-email", validPassword, "Name", null, false, RoleCode.STUDENT, null, null
        ), 1L)).isInstanceOf(BadRequestException.class);

        // Too short password
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", "short", "Name", null, false, RoleCode.STUDENT, null, null
        ), 1L)).isInstanceOf(BadRequestException.class);

        // Exceeds 72 UTF-8 bytes even with 40 characters
        String multiByteTooLong = "а".repeat(40);
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", multiByteTooLong, "Name", null, false, RoleCode.STUDENT, null, null
        ), 1L)).isInstanceOf(BadRequestException.class);

        // EVENT_CURATOR requires eventId and validUntil > validFrom, and existing event
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.EVENT_CURATOR, null, "2026-12-10T00:00:00Z"
        ), 1L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.EVENT_CURATOR, 10L, null
        ), 1L)).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.EVENT_CURATOR, 10L, FIXED_NOW.toString()
        ), 1L)).isInstanceOf(BadRequestException.class);

        when(eventRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.EVENT_CURATOR, 999L, "2026-12-10T00:00:00Z"
        ), 1L)).isInstanceOf(ResourceNotFoundException.class);

        EventEntity archivedEvent = new EventEntity();
        archivedEvent.setId(998L);
        archivedEvent.setArchived(true);
        when(eventRepository.findById(998L)).thenReturn(Optional.of(archivedEvent));
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.EVENT_CURATOR, 998L, "2026-12-10T00:00:00Z"
        ), 1L)).isInstanceOf(ConflictException.class);

        // Global role rejects eventId
        assertThatThrownBy(() -> service.createUser(new CreateUserRequest(
                "u@handoff.local", validPassword, "Name", null, false, RoleCode.STUDENT, 10L, null
        ), 1L)).isInstanceOf(BadRequestException.class);

        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void updateUserShouldUpdateFieldsClearBlankPhoneAndBlockSelfDeactivation() {
        UserEntity admin = buildUser(1L, "admin@handoff.local");
        UserEntity student = buildUser(2L, "student@handoff.local");
        student.setPhoneOrTelegram("@old_handle");
        RoleEntity studentRole = buildRole(4L, RoleCode.STUDENT);
        UserRoleEntity grant = buildRoleGrant(11L, student, studentRole, null, FIXED_NOW, null, 1L);

        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.findById(2L)).thenReturn(Optional.of(student));
        when(userRepository.saveAndFlush(any(UserEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRoleRepository.findAllByUserIdOrderByIdAsc(2L)).thenReturn(List.of(grant));

        assertThatThrownBy(() -> service.updateUser(1L, new UpdateUserRequest(null, null, null, false), 1L))
                .isInstanceOf(ConflictException.class);

        assertThatThrownBy(() -> service.updateUser(2L, new UpdateUserRequest("   ", null, null, null), 1L))
                .isInstanceOf(BadRequestException.class);

        UserManagementDto updated = service.updateUser(
                2L,
                new UpdateUserRequest("  Новое Имя  ", "", true, false),
                1L
        );

        assertThat(updated.fullName()).isEqualTo("Новое Имя");
        assertThat(updated.phoneOrTelegram()).isNull();
        assertThat(updated.isTrusted()).isTrue();
        assertThat(updated.isActive()).isFalse();
        assertThat(updated.roles()).hasSize(1);
    }

    @Test
    void assignAndRevokeRoleShouldValidateOverlapIdorAndSelfAdminRevocation() {
        UserEntity admin = buildUser(1L, "admin@handoff.local");
        UserEntity target = buildUser(2L, "target@handoff.local");
        RoleEntity adminRole = buildRole(1L, RoleCode.ADMIN);
        RoleEntity curatorRole = buildRole(2L, RoleCode.CURATOR);
        RoleEntity eventCuratorRole = buildRole(3L, RoleCode.EVENT_CURATOR);

        EventEntity activeEvent = new EventEntity();
        activeEvent.setId(50L);
        activeEvent.setArchived(false);
        when(userRepository.findById(2L)).thenReturn(Optional.of(target));
        when(eventRepository.findById(50L)).thenReturn(Optional.of(activeEvent));
        when(userRoleRepository.existsOverlappingRoleAssignment(
                eq(2L), eq(RoleCode.EVENT_CURATOR), eq(50L), eq(FIXED_NOW), any()))
                .thenReturn(false);
        when(roleRepository.findByCode(RoleCode.EVENT_CURATOR)).thenReturn(Optional.of(eventCuratorRole));
        when(userRoleRepository.saveAndFlush(any(UserRoleEntity.class))).thenAnswer(inv -> {
            UserRoleEntity entity = inv.getArgument(0);
            entity.setId(900L);
            return entity;
        });

        UserRoleAssignmentDto assigned = service.assignRole(
                2L,
                new AssignUserRoleRequest(RoleCode.EVENT_CURATOR, 50L, null, "2026-12-20"),
                1L
        );
        assertThat(assigned.id()).isEqualTo(900L);
        assertThat(assigned.code()).isEqualTo(RoleCode.EVENT_CURATOR);
        assertThat(assigned.eventId()).isEqualTo(50L);
        assertThat(assigned.validFrom()).isEqualTo(FIXED_NOW);
        assertThat(assigned.validUntil()).isEqualTo(Instant.parse("2026-12-20T23:59:59.999999Z"));
        assertThat(assigned.assignedById()).isEqualTo(1L);

        // Overlapping check throws 409
        when(userRoleRepository.existsOverlappingRoleAssignment(
                eq(2L), eq(RoleCode.CURATOR), eq(null), eq(FIXED_NOW), eq(null)))
                .thenReturn(true);
        assertThatThrownBy(() -> service.assignRole(
                2L,
                new AssignUserRoleRequest(RoleCode.CURATOR, null, null, null),
                1L
        )).isInstanceOf(ConflictException.class);

        // Revoke: IDOR mismatch -> 404
        UserRoleEntity targetsAdmin = buildRoleGrant(300L, target, adminRole, null, FIXED_NOW, null, 1L);
        when(userRoleRepository.findByIdWithUserAndRole(300L)).thenReturn(Optional.of(targetsAdmin));
        assertThatThrownBy(() -> service.revokeRole(1L, 300L, 1L))
                .isInstanceOf(ResourceNotFoundException.class);

        // Revoke: self ADMIN -> 409
        UserRoleEntity selfAdmin = buildRoleGrant(301L, admin, adminRole, null, FIXED_NOW, null, 1L);
        when(userRoleRepository.findByIdWithUserAndRole(301L)).thenReturn(Optional.of(selfAdmin));
        assertThatThrownBy(() -> service.revokeRole(1L, 301L, 1L))
                .isInstanceOf(ConflictException.class);

        // Revoke: self non-ADMIN (e.g. CURATOR) -> allowed
        UserRoleEntity selfCurator = buildRoleGrant(302L, admin, curatorRole, null, FIXED_NOW, null, 1L);
        when(userRoleRepository.findByIdWithUserAndRole(302L)).thenReturn(Optional.of(selfCurator));
        service.revokeRole(1L, 302L, 1L);
        verify(userRoleRepository).delete(selfCurator);
    }

    private static UserEntity buildUser(Long id, String email) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setEmail(email);
        user.setPasswordHash("$2a$10$storedHash");
        user.setFullName("User " + id);
        user.setCreatedAt(FIXED_NOW);
        return user;
    }

    private static RoleEntity buildRole(Long id, RoleCode code) {
        RoleEntity role = new RoleEntity();
        role.setId(id);
        role.setCode(code);
        role.setName(code.name());
        return role;
    }

    private static UserRoleEntity buildRoleGrant(
            Long id,
            UserEntity user,
            RoleEntity role,
            Long eventId,
            Instant validFrom,
            Instant validUntil,
            Long assignedById
    ) {
        UserRoleEntity grant = new UserRoleEntity();
        grant.setId(id);
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        grant.setValidUntil(validUntil);
        grant.setAssignedById(assignedById);
        return grant;
    }

    private static String generatePassword() {
        return "Sec-" + UUID.randomUUID();
    }
}
