package ru.handoff.controller;

import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import ru.handoff.dto.NotificationDto;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import ru.handoff.service.NotificationDispatchService;
import ru.handoff.service.NotificationSseService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class NotificationSseIntegrationTest {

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
    private RequestRepository requestRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private NotificationDispatchService notificationDispatchService;

    @MockitoSpyBean
    private NotificationSseService notificationSseService;

    private final List<Long> createdRequestIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @AfterEach
    void cleanup() {
        for (Long requestId : createdRequestIds) {
            jdbcTemplate.update("DELETE FROM notifications WHERE request_id = ?", requestId);
            jdbcTemplate.update("DELETE FROM requests WHERE id = ?", requestId);
        }
        createdRequestIds.clear();
        for (Long userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM notifications WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        createdUserIds.clear();
        clearInvocations(notificationSseService);
    }

    @Test
    void issueTicketShouldRequireAuthenticationAndReturn201WithTicketAndExpiresAt() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/stream-ticket"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401));

        UserEntity student = persistStudent();
        String token = jwtService.generateAccessToken(student.getId(), student.getEmail());

        MvcResult result = mockMvc.perform(post("/api/v1/notifications/stream-ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.ticket").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("ticket").asString()).hasSizeGreaterThanOrEqualTo(32);
        assertThat(Instant.parse(body.get("expiresAt").asString())).isAfter(Instant.now());
    }

    @Test
    void streamEndpointShouldValidateSingleUseTicketAndIgnoreStaleBearerHeader() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/stream"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/v1/notifications/stream").param("ticket", "invalid-ticket"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401));

        UserEntity student = persistStudent();
        String accessToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        MvcResult ticketResult = mockMvc.perform(post("/api/v1/notifications/stream-ticket")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isCreated())
                .andReturn();
        String rawTicket = objectMapper.readTree(ticketResult.getResponse().getContentAsString())
                .get("ticket").asString();

        mockMvc.perform(get("/api/v1/notifications/stream")
                        .param("ticket", rawTicket)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer stale-expired-token"))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM));

        // Second use of the exact same ticket must fail (single-use)
        mockMvc.perform(get("/api/v1/notifications/stream").param("ticket", rawTicket))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void dispatchServiceShouldPublishSseNotificationOnlyAfterTransactionCommit() {
        UserEntity student = persistStudent();
        RequestEntity bookingRequest = persistRequest(student);
        clearInvocations(notificationSseService);

        transactionTemplate.executeWithoutResult(status -> {
            notificationDispatchService.dispatchRequestApprovedNotification(bookingRequest);
            // Must NOT publish before commit
            verify(notificationSseService, never()).publishNotification(
                    eq(student.getId()),
                    org.mockito.ArgumentMatchers.any(NotificationDto.class)
            );
        });

        verify(notificationSseService).publishNotification(
                eq(student.getId()),
                argThat(dto -> dto.id() != null
                        && dto.requestId().equals(bookingRequest.getId())
                        && dto.notificationType() == NotificationType.REQUEST_APPROVED
                        && !dto.isRead())
        );
    }

    private UserEntity persistStudent() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity user = new UserEntity();
        user.setEmail("sse-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("StrongPass123!"));
        user.setFullName("SSE Test Student");
        user.setTrusted(false);
        user.setActive(true);
        UserEntity saved = userRepository.saveAndFlush(user);
        createdUserIds.add(saved.getId());

        RoleEntity role = roleRepository.findByCode(RoleCode.STUDENT)
                .orElseThrow(() -> new IllegalStateException("Role STUDENT missing"));
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(saved);
        grant.setRole(role);
        grant.setValidFrom(now.minus(1, ChronoUnit.DAYS));
        userRoleRepository.saveAndFlush(grant);
        return saved;
    }

    private RequestEntity persistRequest(UserEntity user) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        RequestEntity entity = new RequestEntity();
        entity.setUser(user);
        entity.setPurpose("SSE integration test");
        entity.setUsageLocation("D401");
        entity.setUsageBuilding("D");
        entity.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        entity.setStartDate(now.plus(1, ChronoUnit.DAYS));
        entity.setEndDate(now.plus(2, ChronoUnit.DAYS));
        entity.setStatus(RequestStatus.APPROVED);
        RequestEntity saved = requestRepository.saveAndFlush(entity);
        createdRequestIds.add(saved.getId());
        return saved;
    }
}
