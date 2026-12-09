package ru.handoff.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.security.PasswordMarkers;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class UserAndRoleRepositoryIntegrationTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String ephemeralSecret = Base64.getEncoder().encodeToString(keyBytes);
        registry.add("app.jwt.secret", () -> ephemeralSecret);
    }

    @Test
    void shouldMapSeededRolesAndPersistUsersSafely() {
        for (RoleCode roleCode : RoleCode.values()) {
            RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
            assertThat(role.getId()).isNotNull();
            assertThat(role.getCode()).isEqualTo(roleCode);
            assertThat(role.getName()).isNotBlank();
            assertThat(role.getDescription()).isNotBlank();
        }

        String rawPassword = "User-" + UUID.randomUUID();
        String passwordHash = passwordEncoder.encode(rawPassword);
        String email = "Repo.User." + UUID.randomUUID() + "@handoff.local";

        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setPasswordHash(passwordHash);
        user.setFullName("Тестовый Пользователь");
        user.setPhoneOrTelegram("@test_user");
        user.setTrusted(true);
        user.setActive(true);

        UserEntity saved = userRepository.saveAndFlush(user);
        entityManager.clear();

        UserEntity found = userRepository.findByEmailIgnoreCase(email.toLowerCase()).orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getFullName()).isEqualTo("Тестовый Пользователь");
        assertThat(found.getPhoneOrTelegram()).isEqualTo("@test_user");
        assertThat(found.isTrusted()).isTrue();
        assertThat(found.isActive()).isTrue();
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(found.toString()).doesNotContain(passwordHash).doesNotContain(rawPassword);

        found.setFullName("Обновлённый Пользователь");
        userRepository.saveAndFlush(found);
        entityManager.clear();

        UserEntity updated = userRepository.findById(saved.getId()).orElseThrow();
        assertThat(updated.getFullName()).isEqualTo("Обновлённый Пользователь");
        assertThat(updated.getUpdatedAt()).isNotNull();
        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(updated.getCreatedAt());
    }

    @Test
    void shouldReturnOnlyActiveWindowRolesForActiveUserIncludingEventCuratorEventId() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        UserEntity assigner = createUser("assigner-" + UUID.randomUUID() + "@handoff.local", true);
        UserEntity targetUser = createUser("target-" + UUID.randomUUID() + "@handoff.local", true);

        Long eventId = insertTestEvent(assigner.getId(), now);

        RoleEntity studentRole = roleRepository.findByCode(RoleCode.STUDENT).orElseThrow();
        RoleEntity curatorRole = roleRepository.findByCode(RoleCode.CURATOR).orElseThrow();
        RoleEntity eventCuratorRole = roleRepository.findByCode(RoleCode.EVENT_CURATOR).orElseThrow();
        RoleEntity adminRole = roleRepository.findByCode(RoleCode.ADMIN).orElseThrow();

        // Active: open-ended validUntil = null
        saveUserRole(targetUser, studentRole, null, now.minus(1, ChronoUnit.DAYS), null, assigner.getId());
        // Active: upper boundary validUntil == now
        saveUserRole(targetUser, curatorRole, null, now.minus(1, ChronoUnit.HOURS), now, assigner.getId());
        // Active: EVENT_CURATOR bound to eventId with lower boundary validFrom == now
        saveUserRole(targetUser, eventCuratorRole, eventId, now, now.plus(1, ChronoUnit.DAYS), assigner.getId());
        // Expired: validUntil < now
        saveUserRole(targetUser, adminRole, null, now.minus(2, ChronoUnit.DAYS), now.minus(1, ChronoUnit.SECONDS), assigner.getId());
        // Not yet active: validFrom > now
        saveUserRole(targetUser, adminRole, null, now.plus(1, ChronoUnit.SECONDS), null, assigner.getId());

        entityManager.flush();
        entityManager.clear();

        List<UserRoleEntity> activeRoles = userRoleRepository.findActiveUserRoles(targetUser.getId(), now);

        assertThat(activeRoles).hasSize(3);
        assertThat(activeRoles)
                .extracting(ur -> ur.getRole().getCode())
                .containsExactlyInAnyOrder(RoleCode.STUDENT, RoleCode.CURATOR, RoleCode.EVENT_CURATOR);

        UserRoleEntity loadedEventCurator = activeRoles.stream()
                .filter(ur -> ur.getRole().getCode() == RoleCode.EVENT_CURATOR)
                .findFirst()
                .orElseThrow();
        assertThat(loadedEventCurator.getEventId()).isEqualTo(eventId);
        assertThat(loadedEventCurator.getAssignedById()).isEqualTo(assigner.getId());
        assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(loadedEventCurator, "role"))
                .isTrue();
        assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(loadedEventCurator, "user"))
                .isFalse();
        assertThat(loadedEventCurator.toString())
                .doesNotContain("user=")
                .doesNotContain("role=")
                .doesNotContain("EVENT_CURATOR")
                .doesNotContain(targetUser.getEmail());
    }

    @Test
    void shouldReturnEmptyRolesWhenUserIsInactive() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        UserEntity inactiveUser = createUser("inactive-" + UUID.randomUUID() + "@handoff.local", false);
        RoleEntity studentRole = roleRepository.findByCode(RoleCode.STUDENT).orElseThrow();

        saveUserRole(inactiveUser, studentRole, null, now.minus(1, ChronoUnit.HOURS), null, null);

        entityManager.flush();
        entityManager.clear();

        List<UserRoleEntity> activeRoles = userRoleRepository.findActiveUserRoles(inactiveUser.getId(), now);
        assertThat(activeRoles).isEmpty();
        assertThat(userRoleRepository.findActiveUserRoles(inactiveUser.getId())).isEmpty();
    }

    @Test
    void shouldSupportExistsByEmailBatchRoleLoadingAndOverlapDetection() {
        Instant t0 = Instant.parse("2026-12-01T00:00:00Z");
        Instant t1 = Instant.parse("2026-12-10T00:00:00Z");
        Instant t2 = Instant.parse("2026-12-20T00:00:00Z");

        UserEntity user1 = createUser("batch1-" + UUID.randomUUID() + "@handoff.local", true);
        UserEntity user2 = createUser("batch2-" + UUID.randomUUID() + "@handoff.local", false);
        assertThat(userRepository.existsByEmailIgnoreCase(user1.getEmail().toUpperCase())).isTrue();
        assertThat(userRepository.existsByEmailIgnoreCase("missing-" + UUID.randomUUID() + "@handoff.local")).isFalse();

        Long event1 = insertTestEvent(user1.getId(), t0);
        Long event2 = insertTestEvent(user1.getId(), t0);

        RoleEntity studentRole = roleRepository.findByCode(RoleCode.STUDENT).orElseThrow();
        RoleEntity eventCuratorRole = roleRepository.findByCode(RoleCode.EVENT_CURATOR).orElseThrow();

        saveUserRole(user1, studentRole, null, t0, null, user1.getId());
        saveUserRole(user1, eventCuratorRole, event1, t0, t1, user1.getId());
        saveUserRole(user2, studentRole, null, t0, t1, user1.getId());

        entityManager.flush();
        entityManager.clear();

        List<UserRoleEntity> singleUserRoles = userRoleRepository.findAllByUserIdOrderByIdAsc(user1.getId());
        assertThat(singleUserRoles).hasSize(2);
        assertThat(singleUserRoles.get(0).getId()).isLessThan(singleUserRoles.get(1).getId());
        assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(singleUserRoles.get(0), "role"))
                .isTrue();

        List<UserRoleEntity> batchRoles = userRoleRepository.findAllByUserIdInOrderByIdAsc(List.of(user1.getId(), user2.getId()));
        assertThat(batchRoles).hasSize(3);
        assertThat(batchRoles.get(0).getId()).isLessThan(batchRoles.get(1).getId());
        assertThat(batchRoles.get(1).getId()).isLessThan(batchRoles.get(2).getId());

        UserRoleEntity loadedWithUserAndRole = userRoleRepository.findByIdWithUserAndRole(singleUserRoles.get(0).getId())
                .orElseThrow();
        assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(loadedWithUserAndRole, "user"))
                .isTrue();
        assertThat(entityManager.getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(loadedWithUserAndRole, "role"))
                .isTrue();

        // Overlapping global open-ended role
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.STUDENT, null, t1, null)).isTrue();
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.STUDENT, null, t1, t2)).isTrue();
        // Different role on same user -> no overlap
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.CURATOR, null, t0, null)).isFalse();

        // EVENT_CURATOR bounded [t0, t1] on event1:
        // Touching boundary [t1, t2] must NOT overlap, while [t0, t2] and open-ended [t0, null) DO overlap
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.EVENT_CURATOR, event1, t1, t2)).isFalse();
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.EVENT_CURATOR, event1, t1.minusSeconds(1), t2)).isTrue();
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.EVENT_CURATOR, event1, t0, null)).isTrue();
        // Different event2 -> no overlap
        assertThat(userRoleRepository.existsOverlappingRoleAssignment(
                user1.getId(), RoleCode.EVENT_CURATOR, event2, t0, t1)).isFalse();
    }

    private UserEntity createUser(String email, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setPasswordHash(PasswordMarkers.DISABLED_PASSWORD_HASH);
        user.setFullName("Test User");
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private void saveUserRole(
            UserEntity user,
            RoleEntity role,
            Long eventId,
            Instant validFrom,
            Instant validUntil,
            Long assignedById
    ) {
        UserRoleEntity userRole = new UserRoleEntity();
        userRole.setUser(user);
        userRole.setRole(role);
        userRole.setEventId(eventId);
        userRole.setValidFrom(validFrom);
        userRole.setValidUntil(validUntil);
        userRole.setAssignedById(assignedById);
        userRoleRepository.save(userRole);
    }

    private Long insertTestEvent(Long createdByUserId, Instant now) {
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
                createdByUserId
        );
    }
}
