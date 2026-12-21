package ru.handoff.controller;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class UserManagementIntegrationTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String ISO_UTC_REGEX =
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z$";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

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
    void securityMatrixShouldEnforce401AndRolePermissionsOnAllFiveUserManagementEndpoints() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, "Sec Admin", null, true, true);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null, "Sec Curator", null, false, true);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId, "Sec Event Curator", null, false, true);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null, "Sec Student", null, false, true);
        UserRoleEntity studentRoleGrant = userRoleRepository.findAllByUserIdOrderByIdAsc(student.getId()).getFirst();

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String createUserJson = objectMapper.writeValueAsString(Map.of(
                "email", "sec-created-" + UUID.randomUUID() + "@handoff.local",
                "password", generatePassword(),
                "fullName", "Created User",
                "roleCode", "STUDENT"
        ));
        String patchUserJson = objectMapper.writeValueAsString(Map.of("isTrusted", true));
        String assignRoleJson = objectMapper.writeValueAsString(Map.of(
                "roleCode", "EVENT_CURATOR",
                "eventId", eventId,
                "validUntil", Instant.now().plus(5, ChronoUnit.DAYS).toString()
        ));

        // 1. Unauthenticated -> 401 on all 5 endpoints
        mockMvc.perform(get("/api/v1/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(createUserJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(patch("/api/v1/users/{id}", student.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(patchUserJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/users/{id}/roles", student.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(assignRoleJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", student.getId(), studentRoleGrant.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT & EVENT_CURATOR -> 403 Forbidden on ALL 5 endpoints
        for (String restrictedToken : List.of(studentToken, eventCuratorToken)) {
            mockMvc.perform(get("/api/v1/users")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(post("/api/v1/users")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createUserJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(patch("/api/v1/users/{id}", student.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(patchUserJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(post("/api/v1/users/{id}/roles", student.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(assignRoleJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", student.getId(), studentRoleGrant.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. CURATOR -> 200 on GET /users, strictly 403 on all 4 write endpoints
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(patch("/api/v1/users/{id}", student.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchUserJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(post("/api/v1/users/{id}/roles", student.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignRoleJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", student.getId(), studentRoleGrant.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // 4. ADMIN -> full access on all 5 endpoints
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson))
                .andExpect(status().isCreated());
        mockMvc.perform(patch("/api/v1/users/{id}", student.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchUserJson))
                .andExpect(status().isOk());
        MvcResult assignedResult = mockMvc.perform(post("/api/v1/users/{id}/roles", student.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignRoleJson))
                .andExpect(status().isCreated())
                .andReturn();
        long assignedRoleId = objectMapper.readTree(assignedResult.getResponse().getContentAsString()).get("id").asLong();
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", student.getId(), assignedRoleId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void listUsersShouldFilterByRoleFlagsAndEscapedSearchWithoutDuplicatesOrPasswordLeak() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, "Admin " + tag, "@adm_" + tag, true, true);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null, "Curator " + tag, "@cur_" + tag, false, true);
        Long eventId = insertTestEvent(admin.getId());

        // User with 2 active roles (STUDENT + EVENT_CURATOR) -> must appear ONCE when filtered by EVENT_CURATOR
        UserEntity multiRoleUser = persistUserWithRole(
                RoleCode.STUDENT, null, "Петров Пётр " + tag, "@petrov_100%_" + tag, true, true);
        addRoleGrant(multiRoleUser, RoleCode.EVENT_CURATOR, eventId, now.minus(1, ChronoUnit.HOURS),
                now.plus(5, ChronoUnit.DAYS), admin.getId());

        // User with expired + future EVENT_CURATOR -> must NOT match ?role=EVENT_CURATOR
        UserEntity inactiveWithExpiredRole = persistUserWithRole(
                RoleCode.STUDENT, null, "O'Connor Alex " + tag, "tg\\box_" + tag, false, false);
        addRoleGrant(inactiveWithExpiredRole, RoleCode.EVENT_CURATOR, eventId, now.minus(5, ChronoUnit.DAYS),
                now.minus(1, ChronoUnit.HOURS), admin.getId());
        addRoleGrant(inactiveWithExpiredRole, RoleCode.EVENT_CURATOR, eventId, now.plus(2, ChronoUnit.DAYS),
                now.plus(5, ChronoUnit.DAYS), admin.getId());

        entityManager.flush();
        entityManager.clear();

        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        // Search by unique tag -> returns exactly our 4 test users sorted by id ASC without passwordHash
        MvcResult tagResult = mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("search", tag))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andReturn();

        JsonNode usersArray = objectMapper.readTree(tagResult.getResponse().getContentAsString());
        assertSortedByLongField(usersArray, "id");
        for (JsonNode userNode : usersArray) {
            assertThat(userNode.has("isTrusted")).isTrue();
            assertThat(userNode.has("isActive")).isTrue();
            assertThat(userNode.has("trusted")).isFalse();
            assertThat(userNode.has("active")).isFalse();
            assertThat(userNode.has("passwordHash")).isFalse();
            assertThat(userNode.get("createdAt").asString()).matches(ISO_UTC_REGEX);
            assertSortedByLongField(userNode.get("roles"), "id");
        }

        // Filter by role=EVENT_CURATOR + tag -> only multiRoleUser, appearing once with both roles
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("role", "EVENT_CURATOR")
                        .param("search", tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(multiRoleUser.getId()))
                .andExpect(jsonPath("$[0].roles", hasSize(2)));

        // Filter by isTrusted=false & isActive=false & tag -> inactiveWithExpiredRole
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("isTrusted", "false")
                        .param("isActive", "false")
                        .param("search", tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(inactiveWithExpiredRole.getId()));

        // Search by phoneOrTelegram with escaped '%' wildcard -> matches only multiRoleUser
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("search", "100%_" + tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(multiRoleUser.getId()));

        // Search with escaped '\' and single quote '\'' -> matches only inactiveWithExpiredRole
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("search", "tg\\box_" + tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(inactiveWithExpiredRole.getId()));

        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("search", "o'connor Alex " + tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(inactiveWithExpiredRole.getId()));

        // SQL injection attempt in search returns 0 safely
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("search", "'; DROP TABLE users; --"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Invalid role enum query parameter -> 400
        mockMvc.perform(get("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("role", "UNKNOWN_ROLE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createUserShouldPersistNormalizedUserAllowLoginAndValidateAllErrorCases() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, "Creator Admin", null, true, true);
        Long eventId = insertTestEvent(admin.getId());
        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String studentRawEmail = "Created.Student." + UUID.randomUUID() + "@DVFU.RU";
        String studentPassword = generatePassword();

        MvcResult createStudentResult = mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", studentRawEmail,
                                "password", studentPassword,
                                "fullName", "  Сидорова Мария  ",
                                "phoneOrTelegram", "  @sidorova_m  ",
                                "isTrusted", true,
                                "roleCode", "STUDENT"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.email").value(studentRawEmail.toLowerCase()))
                .andExpect(jsonPath("$.fullName").value("Сидорова Мария"))
                .andExpect(jsonPath("$.phoneOrTelegram").value("@sidorova_m"))
                .andExpect(jsonPath("$.isTrusted").value(true))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.roles", hasSize(1)))
                .andExpect(jsonPath("$.roles[0].id").isNumber())
                .andExpect(jsonPath("$.roles[0].code").value("STUDENT"))
                .andExpect(jsonPath("$.roles[0].eventId").value(nullValue()))
                .andExpect(jsonPath("$.roles[0].assignedById").value(admin.getId()))
                .andExpect(jsonPath("$.roles[0].validFrom").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.roles[0].validUntil").value(nullValue()))
                .andReturn();

        long createdStudentId = objectMapper.readTree(createStudentResult.getResponse().getContentAsString())
                .get("id").asLong();
        entityManager.flush();
        entityManager.clear();

        UserEntity persistedStudent = userRepository.findById(createdStudentId).orElseThrow();
        assertThat(persistedStudent.getPasswordHash()).startsWith("$2");
        assertThat(persistedStudent.getPasswordHash()).isNotEqualTo(studentPassword);
        assertThat(passwordEncoder.matches(studentPassword, persistedStudent.getPasswordHash())).isTrue();

        // Created user must be able to log in via POST /api/v1/auth/login and call /users/me
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", studentRawEmail,
                                "password", studentPassword
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String studentAccessToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .get("accessToken").asString();
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(createdStudentId))
                .andExpect(jsonPath("$.isTrusted").value(true))
                .andExpect(jsonPath("$.roles[0].code").value("STUDENT"));

        // Create EVENT_CURATOR user
        String ecEmail = "ec-" + UUID.randomUUID() + "@dvfu.ru";
        Instant ecValidUntil = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", ecEmail,
                                "password", generatePassword(),
                                "fullName", "Куратор Мероприятия",
                                "roleCode", "EVENT_CURATOR",
                                "eventId", eventId,
                                "validUntil", ecValidUntil.toString()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isTrusted").value(false))
                .andExpect(jsonPath("$.roles[0].code").value("EVENT_CURATOR"))
                .andExpect(jsonPath("$.roles[0].eventId").value(eventId))
                .andExpect(jsonPath("$.roles[0].validUntil").value(ecValidUntil.toString()))
                .andExpect(jsonPath("$.roles[0].assignedById").value(admin.getId()));

        // Duplicate email (different case) -> 409 Conflict
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", studentRawEmail.toUpperCase(),
                                "password", generatePassword(),
                                "fullName", "Duplicate User",
                                "roleCode", "STUDENT"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 400 Bad Request validations: short password, >72 bytes ASCII, >72 bytes UTF-8 Cyrillic, invalid email
        for (String badPassword : List.of("1234567", "A".repeat(73), "а".repeat(40))) {
            mockMvc.perform(post("/api/v1/users")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "email", "badpw-" + UUID.randomUUID() + "@dvfu.ru",
                                    "password", badPassword,
                                    "fullName", "User",
                                    "roleCode", "STUDENT"
                            ))))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "not-an-email",
                                "password", generatePassword(),
                                "fullName", "   ",
                                "roleCode", "STUDENT"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.email").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.fullName").isNotEmpty());

        // EVENT_CURATOR missing eventId / missing validUntil / past validUntil -> 400
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "ec-no-event-" + UUID.randomUUID() + "@dvfu.ru",
                                "password", generatePassword(),
                                "fullName", "EC User",
                                "roleCode", "EVENT_CURATOR",
                                "validUntil", ecValidUntil.toString()
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "ec-no-until-" + UUID.randomUUID() + "@dvfu.ru",
                                "password", generatePassword(),
                                "fullName", "EC User",
                                "roleCode", "EVENT_CURATOR",
                                "eventId", eventId
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "ec-past-" + UUID.randomUUID() + "@dvfu.ru",
                                "password", generatePassword(),
                                "fullName", "EC User",
                                "roleCode", "EVENT_CURATOR",
                                "eventId", eventId,
                                "validUntil", Instant.now().minus(1, ChronoUnit.DAYS).toString()
                        ))))
                .andExpect(status().isBadRequest());

        // STUDENT with eventId -> 400
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "stud-event-" + UUID.randomUUID() + "@dvfu.ru",
                                "password", generatePassword(),
                                "fullName", "Student",
                                "roleCode", "STUDENT",
                                "eventId", eventId
                        ))))
                .andExpect(status().isBadRequest());

        // EVENT_CURATOR with non-existent eventId -> 404
        mockMvc.perform(post("/api/v1/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "ec-missing-ev-" + UUID.randomUUID() + "@dvfu.ru",
                                "password", generatePassword(),
                                "fullName", "EC Missing Event",
                                "roleCode", "EVENT_CURATOR",
                                "eventId", 9999999L,
                                "validUntil", ecValidUntil.toString()
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void patchUserShouldUpdateProfileClearPhonePreventSelfDeactivationAndRejectErrors() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, "Patch Admin", null, true, true);
        String studentPassword = generatePassword();
        UserEntity target = persistUserWithRole(
                RoleCode.STUDENT, null, "Initial Name", "@old_tg", false, true, studentPassword);
        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        mockMvc.perform(patch("/api/v1/users/{id}", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "  Updated Full Name  ",
                                "phoneOrTelegram", "  @new_tg  ",
                                "isTrusted", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(target.getId()))
                .andExpect(jsonPath("$.fullName").value("Updated Full Name"))
                .andExpect(jsonPath("$.phoneOrTelegram").value("@new_tg"))
                .andExpect(jsonPath("$.isTrusted").value(true))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        // Clear phoneOrTelegram via "" and deactivate target user
        Map<String, Object> clearAndDeactivate = new LinkedHashMap<>();
        clearAndDeactivate.put("phoneOrTelegram", "");
        clearAndDeactivate.put("isActive", false);

        mockMvc.perform(patch("/api/v1/users/{id}", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clearAndDeactivate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneOrTelegram").value(nullValue()))
                .andExpect(jsonPath("$.isActive").value(false));

        // Deactivated user cannot log in (403 Forbidden)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", target.getEmail(),
                                "password", studentPassword
                        ))))
                .andExpect(status().isForbidden());

        // Blank fullName -> 400 Bad Request
        mockMvc.perform(patch("/api/v1/users/{id}", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"   \"}"))
                .andExpect(status().isBadRequest());

        // Non-existent user -> 404 Not Found
        mockMvc.perform(patch("/api/v1/users/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isTrusted\":true}"))
                .andExpect(status().isNotFound());

        // Admin self-deactivation -> 409 Conflict
        mockMvc.perform(patch("/api/v1/users/{id}", admin.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void assignAndRevokeRolesShouldEnforceValidityOverlapIdorAndSelfLockout() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, "Role Admin", null, true, true);
        UserEntity userA = persistUserWithRole(RoleCode.STUDENT, null, "User A", null, false, true);
        UserEntity userB = persistUserWithRole(RoleCode.STUDENT, null, "User B", null, false, true);
        Long event1 = insertTestEvent(admin.getId());
        Long event2 = insertTestEvent(admin.getId());

        UserRoleEntity adminRoleGrant = userRoleRepository.findAllByUserIdOrderByIdAsc(admin.getId()).getFirst();
        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        // Assign EVENT_CURATOR on event1
        String t0 = "2026-12-01T09:00:00Z";
        String t1 = "2026-12-10T18:00:00Z";
        String t2 = "2026-12-20T18:00:00Z";

        MvcResult assignEcResult = mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", event1,
                                "validFrom", t0,
                                "validUntil", t1
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.code").value("EVENT_CURATOR"))
                .andExpect(jsonPath("$.eventId").value(event1))
                .andExpect(jsonPath("$.validFrom").value(t0))
                .andExpect(jsonPath("$.validUntil").value(t1))
                .andExpect(jsonPath("$.assignedById").value(admin.getId()))
                .andReturn();
        long ecRoleGrantId = objectMapper.readTree(assignEcResult.getResponse().getContentAsString())
                .get("id").asLong();

        // Overlapping EVENT_CURATOR on same event1 -> 409 Conflict
        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", event1,
                                "validFrom", "2026-12-05T09:00:00Z",
                                "validUntil", t2
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // Non-overlapping subsequent [t1, t2] on event1 -> 201 Created
        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", event1,
                                "validFrom", t1,
                                "validUntil", t2
                        ))))
                .andExpect(status().isCreated());

        // Different event2 with overlapping dates -> 201 Created
        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", event2,
                                "validFrom", t0,
                                "validUntil", t1
                        ))))
                .andExpect(status().isCreated());

        // Assign global CURATOR role without dates -> 201, then duplicate overlapping CURATOR -> 409
        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", "CURATOR"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("CURATOR"))
                .andExpect(jsonPath("$.eventId").value(nullValue()))
                .andExpect(jsonPath("$.validUntil").value(nullValue()))
                .andExpect(jsonPath("$.assignedById").value(admin.getId()));

        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", "CURATOR"))))
                .andExpect(status().isConflict());

        // 400 validations: validUntil <= validFrom, incomplete EVENT_CURATOR, global role with eventId
        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", event1,
                                "validFrom", t1,
                                "validUntil", t0
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", "EVENT_CURATOR"))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "ADMIN",
                                "eventId", event1
                        ))))
                .andExpect(status().isBadRequest());

        // 404 for missing user and missing event
        mockMvc.perform(post("/api/v1/users/{id}/roles", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roleCode", "CURATOR"))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/users/{id}/roles", userA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", 9999999L,
                                "validFrom", t1,
                                "validUntil", t2
                        ))))
                .andExpect(status().isNotFound());

        // DELETE IDOR protection: deleting userA's role through userB's path -> 404, role stays intact
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", userB.getId(), ecRoleGrantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());
        assertThat(userRoleRepository.findById(ecRoleGrantId)).isPresent();

        // DELETE non-existent userRoleId -> 404
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", userA.getId(), 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // DELETE self ADMIN -> 409 Conflict, admin role stays intact
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", admin.getId(), adminRoleGrant.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        assertThat(userRoleRepository.findById(adminRoleGrant.getId())).isPresent();

        // Valid DELETE -> 204 No Content, row deleted
        mockMvc.perform(delete("/api/v1/users/{id}/roles/{userRoleId}", userA.getId(), ecRoleGrantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();
        assertThat(userRoleRepository.findById(ecRoleGrantId)).isEmpty();
    }

    private UserEntity persistUserWithRole(
            RoleCode roleCode,
            Long eventId,
            String fullName,
            String phoneOrTelegram,
            boolean trusted,
            boolean active
    ) {
        return persistUserWithRole(roleCode, eventId, fullName, phoneOrTelegram, trusted, active, generatePassword());
    }

    private UserEntity persistUserWithRole(
            RoleCode roleCode,
            Long eventId,
            String fullName,
            String phoneOrTelegram,
            boolean trusted,
            boolean active,
            String rawPassword
    ) {
        UserEntity user = new UserEntity();
        user.setEmail(roleCode.name().toLowerCase() + "-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setFullName(fullName);
        user.setPhoneOrTelegram(phoneOrTelegram);
        user.setTrusted(trusted);
        user.setActive(active);
        UserEntity savedUser = userRepository.saveAndFlush(user);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        addRoleGrant(savedUser, roleCode, eventId, now.minus(1, ChronoUnit.HOURS), null, savedUser.getId());
        return savedUser;
    }

    private void addRoleGrant(
            UserEntity user,
            RoleCode roleCode,
            Long eventId,
            Instant validFrom,
            Instant validUntil,
            Long assignedById
    ) {
        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        grant.setValidUntil(validUntil);
        grant.setAssignedById(assignedById);
        userRoleRepository.saveAndFlush(grant);
    }

    private Long insertTestEvent(Long createdByUserId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "UserMgmt Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private static void assertSortedByLongField(JsonNode arrayNode, String fieldName) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            ids.add(node.get(fieldName).asLong());
        }
        assertThat(ids).isSorted();
    }

    private static String generatePassword() {
        return "Sec-" + UUID.randomUUID();
    }
}
