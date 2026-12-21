package ru.handoff.security;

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
import ru.handoff.config.JwtProperties;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthAndProfileSecurityIntegrationTest {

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
    private JwtProperties jwtProperties;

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
    void loginShouldSucceedCaseInsensitivelyForActiveUser() throws Exception {
        String rawPassword = generatePassword();
        UserEntity user = persistUser("Student.Case." + UUID.randomUUID() + "@handoff.local", rawPassword, false, true);

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", user.getEmail().toUpperCase(),
                                "password", rawPassword
                        ))))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value((int) jwtService.getAccessExpirationSeconds()))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        JwtClaims accessClaims = jwtService.parseAccessToken(body.get("accessToken").asString());
        JwtClaims refreshClaims = jwtService.parseRefreshToken(body.get("refreshToken").asString());

        assertThat(accessClaims.userId()).isEqualTo(user.getId());
        assertThat(accessClaims.email()).isEqualTo(user.getEmail());
        assertThat(refreshClaims.userId()).isEqualTo(user.getId());
        assertThat(refreshClaims.email()).isEqualTo(user.getEmail());
    }

    @Test
    void loginShouldPreventAccountEnumerationAndEnforceSecurityChecks() throws Exception {
        String activePassword = generatePassword();
        UserEntity activeUser = persistUser("active-" + UUID.randomUUID() + "@handoff.local", activePassword, false, true);

        String inactivePassword = generatePassword();
        UserEntity inactiveUser = persistUser("inactive-" + UUID.randomUUID() + "@handoff.local", inactivePassword, false, false);

        UserEntity disabledMarkerUser = persistUserWithRawHash(
                "disabled-" + UUID.randomUUID() + "@handoff.local",
                PasswordMarkers.DISABLED_PASSWORD_HASH,
                false,
                true
        );

        String wrongPasswordResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", activeUser.getEmail(),
                                "password", generatePassword()
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String unknownEmailResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "nonexistent-" + UUID.randomUUID() + "@handoff.local",
                                "password", generatePassword()
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String inactiveWrongPasswordResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", inactiveUser.getEmail(),
                                "password", generatePassword()
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(objectMapper.readTree(wrongPasswordResult).get("message").asString())
                .isEqualTo(objectMapper.readTree(unknownEmailResult).get("message").asString())
                .isEqualTo(objectMapper.readTree(inactiveWrongPasswordResult).get("message").asString());

        // Attempting login with the disabled sentinel marker itself must also return 401.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", disabledMarkerUser.getEmail(),
                                "password", PasswordMarkers.DISABLED_PASSWORD_HASH
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Inactive user with the valid password gets 403 Forbidden.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", inactiveUser.getEmail(),
                                "password", inactivePassword
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));

        // Invalid email and blank fields return 400 Bad Request.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.email").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.password").isNotEmpty());
    }

    @Test
    void refreshShouldIssueNewTokensAndBypassStaleBearerHeaderAndRejectInvalidCases() throws Exception {
        String rawPassword = generatePassword();
        UserEntity user = persistUser("refresh-" + UUID.randomUUID() + "@handoff.local", rawPassword, true, true);
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", user.getEmail(),
                                "password", rawPassword
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode loginBody = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String validRefreshToken = loginBody.get("refreshToken").asString();
        String validAccessToken = loginBody.get("accessToken").asString();
        String expiredAccessToken = issueExpiredToken(user.getId(), user.getEmail(), JwtTokenType.ACCESS);
        String expiredRefreshToken = issueExpiredToken(user.getId(), user.getEmail(), JwtTokenType.REFRESH);

        // Even with an expired Authorization: Bearer header, /auth/refresh must succeed.
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", validRefreshToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value((int) jwtService.getAccessExpirationSeconds()))
                .andReturn();

        JsonNode refreshedBody = objectMapper.readTree(refreshResult.getResponse().getContentAsString());
        String rotatedRefreshToken = refreshedBody.get("refreshToken").asString();
        assertThat(rotatedRefreshToken).isNotEqualTo(validRefreshToken);
        assertThat(jwtService.parseAccessToken(refreshedBody.get("accessToken").asString()).userId()).isEqualTo(user.getId());
        assertThat(jwtService.parseRefreshToken(rotatedRefreshToken).userId()).isEqualTo(user.getId());

        // Reusing the previously rotated refresh token must be rejected with 401.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", validRefreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Blank refreshToken -> 400 Bad Request
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.refreshToken").isNotEmpty());

        // Access token passed to /auth/refresh must be rejected with 401.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", validAccessToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Expired refresh token must be rejected with 401.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", expiredRefreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Tampered and foreign-signed refresh tokens must be rejected with 401.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", tamperToken(rotatedRefreshToken)))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", issueForeignRefreshToken(user.getId(), user.getEmail())
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Deactivating the user must cause /auth/refresh to return 403 Forbidden.
        user.setActive(false);
        userRepository.saveAndFlush(user);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", rotatedRefreshToken))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));

        // Disabled password marker must cause /auth/refresh to return 401 Unauthorized.
        user.setActive(true);
        user.setPasswordHash(PasswordMarkers.DISABLED_PASSWORD_HASH);
        userRepository.saveAndFlush(user);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", rotatedRefreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void usersMeShouldReturnActiveRolesAndExactJsonContractAndRejectInvalidTokens() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String rawPassword = generatePassword();
        UserEntity user = persistUser("me-" + UUID.randomUUID() + "@handoff.local", rawPassword, true, true);

        Long eventId = insertTestEvent(user.getId(), now);

        RoleEntity studentRole = roleRepository.findByCode(RoleCode.STUDENT).orElseThrow();
        RoleEntity eventCuratorRole = roleRepository.findByCode(RoleCode.EVENT_CURATOR).orElseThrow();
        RoleEntity curatorRole = roleRepository.findByCode(RoleCode.CURATOR).orElseThrow();
        RoleEntity adminRole = roleRepository.findByCode(RoleCode.ADMIN).orElseThrow();

        saveUserRole(user, studentRole, null, now.minus(2, ChronoUnit.DAYS), null);
        saveUserRole(user, eventCuratorRole, eventId, now.minus(1, ChronoUnit.HOURS), now.plus(2, ChronoUnit.DAYS));
        // Expired and future role grants must NOT be returned in /users/me.
        saveUserRole(user, curatorRole, null, now.minus(5, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS));
        saveUserRole(user, adminRole, null, now.plus(1, ChronoUnit.HOURS), null);

        entityManager.flush();
        entityManager.clear();

        String accessToken = jwtService.generateAccessToken(user.getId(), user.getEmail());
        String refreshToken = jwtService.generateRefreshToken(user.getId(), user.getEmail());
        String expiredAccessToken = issueExpiredToken(user.getId(), user.getEmail(), JwtTokenType.ACCESS);

        // Missing token -> 401
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/api/v1/users/me"));

        // Blank Bearer token -> 401
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer   "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Refresh token in Bearer -> 401
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Tampered token -> 401
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tamperToken(accessToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Expired token -> 401
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredAccessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Valid accessToken -> 200 with exact DTO contract
        MvcResult meResult = mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(user.getId()))
                .andExpect(jsonPath("$.email").value(user.getEmail()))
                .andExpect(jsonPath("$.fullName").value(user.getFullName()))
                .andExpect(jsonPath("$.phoneOrTelegram").value("@test_tg"))
                .andExpect(jsonPath("$.isTrusted").value(true))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.trusted").doesNotExist())
                .andExpect(jsonPath("$.active").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andExpect(jsonPath("$.roles", hasSize(2)))
                .andExpect(jsonPath("$.roles[*].code", containsInAnyOrder("STUDENT", "EVENT_CURATOR")))
                .andExpect(jsonPath("$.roles[0].validFrom").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.roles[1].validFrom").value(matchesPattern(ISO_UTC_REGEX)))
                .andReturn();

        JsonNode meJson = objectMapper.readTree(meResult.getResponse().getContentAsString());
        JsonNode eventCuratorNode = findRoleNode(meJson.get("roles"), "EVENT_CURATOR");
        assertThat(eventCuratorNode.get("eventId").asLong()).isEqualTo(eventId);
        assertThat(eventCuratorNode.get("validUntil").asString()).matches(ISO_UTC_REGEX);

        JsonNode studentNode = findRoleNode(meJson.get("roles"), "STUDENT");
        assertThat(studentNode.get("eventId").isNull()).isTrue();
        assertThat(studentNode.get("validUntil").isNull()).isTrue();

        // Deactivate user in DB after token issuance -> 403 Forbidden on /users/me.
        UserEntity persisted = userRepository.findById(user.getId()).orElseThrow();
        persisted.setActive(false);
        userRepository.saveAndFlush(persisted);

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.path").value("/api/v1/users/me"));

        // Resetting password hash to disabled marker after token issuance -> 401 Unauthorized.
        persisted.setActive(true);
        persisted.setPasswordHash(PasswordMarkers.DISABLED_PASSWORD_HASH);
        userRepository.saveAndFlush(persisted);

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    private UserEntity persistUser(String email, String rawPassword, boolean trusted, boolean active) {
        return persistUserWithRawHash(email, passwordEncoder.encode(rawPassword), trusted, active);
    }

    private UserEntity persistUserWithRawHash(String email, String passwordHash, boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setPasswordHash(passwordHash);
        user.setFullName("Иванов Иван Иванович");
        user.setPhoneOrTelegram("@test_tg");
        user.setTrusted(trusted);
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private void saveUserRole(
            UserEntity user,
            RoleEntity role,
            Long eventId,
            Instant validFrom,
            Instant validUntil
    ) {
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        grant.setValidUntil(validUntil);
        userRoleRepository.save(grant);
    }

    private Long insertTestEvent(Long createdByUserId, Instant now) {
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "Auth Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private String issueExpiredToken(Long userId, String email, JwtTokenType tokenType) {
        long shiftSeconds = tokenType == JwtTokenType.ACCESS
                ? jwtProperties.getAccessExpirationSeconds() + 60L
                : jwtProperties.getRefreshExpirationSeconds() + 60L;
        Clock pastClock = Clock.fixed(Instant.now().minusSeconds(shiftSeconds), ZoneOffset.UTC);
        JwtService pastJwtService = new JwtService(jwtProperties, pastClock);
        return tokenType == JwtTokenType.ACCESS
                ? pastJwtService.generateAccessToken(userId, email)
                : pastJwtService.generateRefreshToken(userId, email);
    }

    private String issueForeignRefreshToken(Long userId, String email) {
        byte[] foreignKey = new byte[32];
        SECURE_RANDOM.nextBytes(foreignKey);
        JwtProperties foreignProps = new JwtProperties();
        foreignProps.setSecret(Base64.getEncoder().encodeToString(foreignKey));
        foreignProps.setAccessExpirationSeconds(jwtProperties.getAccessExpirationSeconds());
        foreignProps.setRefreshExpirationSeconds(jwtProperties.getRefreshExpirationSeconds());
        foreignProps.validate();
        return new JwtService(foreignProps).generateRefreshToken(userId, email);
    }

    private static String tamperToken(String token) {
        String[] parts = token.split("\\.");
        char flipped = parts[2].charAt(0) == 'a' ? 'b' : 'a';
        return parts[0] + "." + parts[1] + "." + flipped + parts[2].substring(1);
    }

    private static JsonNode findRoleNode(JsonNode rolesArray, String roleCode) {
        for (JsonNode node : rolesArray) {
            if (roleCode.equals(node.get("code").asString())) {
                return node;
            }
        }
        throw new AssertionError("Role " + roleCode + " not found in roles array");
    }

    private static String generatePassword() {
        return "Sec-" + UUID.randomUUID();
    }
}
