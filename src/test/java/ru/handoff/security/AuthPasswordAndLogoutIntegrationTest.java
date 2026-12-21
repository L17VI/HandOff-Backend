package ru.handoff.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthPasswordAndLogoutIntegrationTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern RESET_TOKEN_PATTERN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private final List<Long> createdUserIds = new CopyOnWriteArrayList<>();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String ephemeralSecret = Base64.getEncoder().encodeToString(keyBytes);
        registry.add("app.jwt.secret", () -> ephemeralSecret);
        registry.add("app.security.auth-rate-limit.enabled", () -> "false");
        registry.add("app.mail.enabled", () -> "true");
        registry.add("app.mail.from", () -> "noreply@handoff.local");
        registry.add("app.auth.password-reset.token-ttl-seconds", () -> "1800");
        registry.add("app.auth.password-reset.frontend-base-url", () -> "http://localhost:5173");
    }

    @BeforeEach
    void resetMailMock() {
        clearInvocations(javaMailSender);
    }

    @AfterEach
    void cleanup() {
        deleteByIds("DELETE FROM password_reset_tokens WHERE user_id = ?", createdUserIds);
        deleteByIds("DELETE FROM refresh_tokens WHERE user_id = ?", createdUserIds);
        deleteByIds("DELETE FROM user_roles WHERE user_id = ?", createdUserIds);
        deleteByIds("DELETE FROM users WHERE id = ?", createdUserIds);
        createdUserIds.clear();
    }

    @Test
    void changePasswordValidatesInputAndRevokesRefreshTokens() throws Exception {
        String oldPassword = generatePassword();
        String newPassword = generatePassword();
        UserEntity user = createUser(oldPassword, true);

        // Unauthenticated -> 401
        mockMvc.perform(post("/api/v1/users/me/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", oldPassword,
                                "newPassword", newPassword
                        ))))
                .andExpect(status().isUnauthorized());

        JsonNode tokens = login(user.getEmail(), oldPassword);
        String accessToken = tokens.get("accessToken").asString();
        String oldRefreshToken = tokens.get("refreshToken").asString();

        // Wrong current password -> 400
        mockMvc.perform(post("/api/v1/users/me/change-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", generatePassword(),
                                "newPassword", newPassword
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));

        // Same password -> 400
        mockMvc.perform(post("/api/v1/users/me/change-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", oldPassword,
                                "newPassword", oldPassword
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("New password must differ from current password"));

        // Short new password -> 400
        mockMvc.perform(post("/api/v1/users/me/change-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", oldPassword,
                                "newPassword", "short"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.newPassword").isNotEmpty());

        // Valid change -> 204
        mockMvc.perform(post("/api/v1/users/me/change-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", oldPassword,
                                "newPassword", newPassword
                        ))))
                .andExpect(status().isNoContent());

        // Old password fails -> 401
        performLogin(user.getEmail(), oldPassword).andExpect(status().isUnauthorized());

        // New password succeeds -> 200
        login(user.getEmail(), newPassword);

        // Old refresh token was revoked -> 401
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", oldRefreshToken))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordResetRequestPreventsEnumerationAndStoresOnlySha256Hash() throws Exception {
        String password = generatePassword();
        UserEntity activeUser = createUser(password, true);
        UserEntity inactiveUser = createUser(password, false);

        String missingBody = requestPasswordReset("missing-" + UUID.randomUUID() + "@handoff.local")
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String inactiveBody = requestPasswordReset(inactiveUser.getEmail())
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));

        String activeBody = requestPasswordReset(activeUser.getEmail().toUpperCase())
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(activeBody).get("message").asString())
                .isEqualTo(objectMapper.readTree(missingBody).get("message").asString())
                .isEqualTo(objectMapper.readTree(inactiveBody).get("message").asString());

        String rawToken = captureSingleSentResetToken(activeUser.getEmail());
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT token_hash FROM password_reset_tokens WHERE user_id = ? AND used_at IS NULL",
                String.class,
                activeUser.getId()
        );
        assertThat(storedHash)
                .isEqualTo(TokenHashSupport.sha256Hex(rawToken))
                .isNotEqualTo(rawToken);
    }

    @Test
    void passwordResetConfirmChangesPasswordRevokesRefreshTokensAndEnforcesSingleUseAndExpiry() throws Exception {
        String oldPassword = generatePassword();
        String newPassword = generatePassword();
        UserEntity user = createUser(oldPassword, true);
        String oldRefreshToken = login(user.getEmail(), oldPassword).get("refreshToken").asString();

        // Unknown/forged token -> 400
        confirmPasswordReset("forged-" + UUID.randomUUID(), newPassword)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired password reset token"));

        // First request token is invalidated by a second request
        requestPasswordReset(user.getEmail()).andExpect(status().isAccepted());
        String firstToken = captureSentResetTokenAtCall(1, 0, user.getEmail());
        requestPasswordReset(user.getEmail()).andExpect(status().isAccepted());
        String secondToken = captureSentResetTokenAtCall(2, 1, user.getEmail());

        confirmPasswordReset(firstToken, newPassword)
                .andExpect(status().isBadRequest());

        // Valid second token succeeds -> 204
        confirmPasswordReset(secondToken, newPassword)
                .andExpect(status().isNoContent());

        // Reusing second token -> 400
        confirmPasswordReset(secondToken, generatePassword())
                .andExpect(status().isBadRequest());

        // Old password fails, new password works, old refresh token revoked
        performLogin(user.getEmail(), oldPassword).andExpect(status().isUnauthorized());
        login(user.getEmail(), newPassword);
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", oldRefreshToken))))
                .andExpect(status().isUnauthorized());

        // Expired token -> 400
        clearInvocations(javaMailSender);
        requestPasswordReset(user.getEmail()).andExpect(status().isAccepted());
        String expiredToken = captureSingleSentResetToken(user.getEmail());
        jdbcTemplate.update(
                "UPDATE password_reset_tokens SET created_at = ?, expires_at = ? WHERE token_hash = ?",
                Timestamp.from(Instant.now().minus(Duration.ofHours(2))),
                Timestamp.from(Instant.now().minus(Duration.ofHours(1))),
                TokenHashSupport.sha256Hex(expiredToken)
        );
        confirmPasswordReset(expiredToken, generatePassword())
                .andExpect(status().isBadRequest());

        // Inactive user with otherwise valid token -> 400
        clearInvocations(javaMailSender);
        requestPasswordReset(user.getEmail()).andExpect(status().isAccepted());
        String deactivatedUserToken = captureSingleSentResetToken(user.getEmail());
        user.setActive(false);
        userRepository.saveAndFlush(user);
        confirmPasswordReset(deactivatedUserToken, generatePassword())
                .andExpect(status().isBadRequest());
    }

    @Test
    void logoutIsIdempotentBypassesExpiredBearerAndRotatesRefreshTokens() throws Exception {
        String password = generatePassword();
        UserEntity user = createUser(password, true);
        JsonNode loginTokens = login(user.getEmail(), password);
        String accessToken = loginTokens.get("accessToken").asString();
        String refreshToken = loginTokens.get("refreshToken").asString();

        // Access token or garbage passed to /auth/logout -> 401
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", accessToken))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", "not-a-jwt"))))
                .andExpect(status().isUnauthorized());

        // Rotation: refresh returns a new token and invalidates the old one
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isOk())
                .andReturn();
        String rotatedRefresh = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .get("refreshToken").asString();
        assertThat(rotatedRefresh).isNotEqualTo(refreshToken);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isUnauthorized());

        // Logout works even with an expired Authorization: Bearer header
        String expiredAccessToken = issueExpiredAccessToken(user.getId(), user.getEmail());
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(expiredAccessToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", rotatedRefresh))))
                .andExpect(status().isNoContent());

        // Repeated logout is idempotent -> 204
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", rotatedRefresh))))
                .andExpect(status().isNoContent());

        // Refresh after logout -> 401
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", rotatedRefresh))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentRefreshAllowsExactlyOneSuccess() throws Exception {
        String password = generatePassword();
        UserEntity user = createUser(password, true);
        String refreshToken = login(user.getEmail(), password).get("refreshToken").asString();
        String payload = objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken));

        List<Integer> statuses = runConcurrently(
                () -> mockMvc.perform(post("/api/v1/auth/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus(),
                () -> mockMvc.perform(post("/api/v1/auth/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus()
        );

        assertThat(statuses).containsExactlyInAnyOrder(200, 401);
    }

    @Test
    void concurrentPasswordResetConfirmAllowsExactlyOneSuccess() throws Exception {
        String oldPassword = generatePassword();
        String newPassword = generatePassword();
        UserEntity user = createUser(oldPassword, true);

        requestPasswordReset(user.getEmail()).andExpect(status().isAccepted());
        String rawToken = captureSingleSentResetToken(user.getEmail());
        String payload = objectMapper.writeValueAsString(Map.of(
                "token", rawToken,
                "newPassword", newPassword
        ));

        List<Integer> statuses = runConcurrently(
                () -> mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus(),
                () -> mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus()
        );

        assertThat(statuses).containsExactlyInAnyOrder(204, 400);
        login(user.getEmail(), newPassword);
    }

    private <T> List<T> runConcurrently(ThrowingCallable<T> first, ThrowingCallable<T> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<T> f1 = executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return first.call();
            });
            Future<T> f2 = executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return second.call();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    private org.springframework.test.web.servlet.ResultActions performLogin(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "email", email,
                        "password", password
                ))));
    }

    private JsonNode login(String email, String password) throws Exception {
        MvcResult result = performLogin(email, password)
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private org.springframework.test.web.servlet.ResultActions requestPasswordReset(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/password-reset/request")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email))));
    }

    private org.springframework.test.web.servlet.ResultActions confirmPasswordReset(String token, String newPassword)
            throws Exception {
        return mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "token", token,
                        "newPassword", newPassword
                ))));
    }

    private String captureSingleSentResetToken(String expectedEmail) {
        return captureSentResetTokenAtCall(1, 0, expectedEmail);
    }

    private String captureSentResetTokenAtCall(int expectedTotalCalls, int index, String expectedEmail) {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, times(expectedTotalCalls)).send(captor.capture());
        SimpleMailMessage msg = captor.getAllValues().get(index);
        assertThat(msg.getTo()).containsExactly(expectedEmail);
        Matcher matcher = RESET_TOKEN_PATTERN.matcher(msg.getText() != null ? msg.getText() : "");
        assertThat(matcher.find()).as("Reset link token must be present in email body").isTrue();
        return matcher.group(1);
    }

    private String issueExpiredAccessToken(Long userId, String email) {
        long shiftSeconds = jwtProperties.getAccessExpirationSeconds() + 60L;
        Clock pastClock = Clock.fixed(Instant.now().minusSeconds(shiftSeconds), ZoneOffset.UTC);
        return new JwtService(jwtProperties, pastClock).generateAccessToken(userId, email);
    }

    private UserEntity createUser(String rawPassword, boolean active) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UserEntity user = new UserEntity();
        user.setEmail("pwreset-" + suffix + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setFullName("Password Test " + suffix);
        user.setTrusted(false);
        user.setActive(active);
        user = userRepository.saveAndFlush(user);
        createdUserIds.add(user.getId());

        RoleEntity studentRole = roleRepository.findByCode(RoleCode.STUDENT).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(studentRole);
        grant.setValidFrom(Instant.now().minus(Duration.ofHours(1)));
        userRoleRepository.saveAndFlush(grant);
        return user;
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String generatePassword() {
        return "Pw-" + UUID.randomUUID();
    }

    private void deleteByIds(String sql, List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String expanded = sql.replace("?", "(" + placeholders + ")").replace("= (", "IN (");
        jdbcTemplate.update(expanded, ids.toArray());
    }

    @FunctionalInterface
    private interface ThrowingCallable<T> {
        T call() throws Exception;
    }
}
