package ru.handoff.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.handoff.config.SecurityConfig;
import ru.handoff.dto.MarkAllNotificationsReadResponse;
import ru.handoff.dto.NotificationDto;
import ru.handoff.dto.NotificationPageDto;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.RoleCode;
import ru.handoff.exception.GlobalExceptionHandler;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.ApiErrorResponseWriter;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.security.JwtService;
import ru.handoff.security.RestAccessDeniedHandler;
import ru.handoff.security.RestAuthenticationEntryPoint;
import ru.handoff.service.NotificationService;
import ru.handoff.service.NotificationSseService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = NotificationController.class)
@Import({
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        ApiErrorResponseWriter.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "springdoc.swagger-ui.enabled=false",
        "springdoc.api-docs.enabled=false"
})
class NotificationControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private NotificationSseService notificationSseService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserRoleRepository userRoleRepository;

    @Test
    void unauthenticatedRequestsShouldReturn401ForAllEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(patch("/api/v1/notifications/10/read"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/notifications/read-all"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(notificationService);
    }

    @Test
    void getNotificationsShouldSerializeIsReadAndPageFieldsProperly() throws Exception {
        AuthenticatedUserPrincipal student = principal(10L, RoleCode.STUDENT);
        Instant createdAt = Instant.parse("2026-12-19T07:00:00Z");
        Instant readAt = Instant.parse("2026-12-19T07:30:00Z");

        NotificationDto unread = new NotificationDto(
                2L, 42L, NotificationType.REQUEST_APPROVED, "Одобрено", "Заявка #42", false, null, createdAt);
        NotificationDto read = new NotificationDto(
                1L, null, NotificationType.RETURN_REMINDER, "Напоминание", "Скоро возврат", true, readAt, createdAt);
        NotificationPageDto pageDto = new NotificationPageDto(List.of(unread, read), 0, 20, 2L, 1, 1L);

        when(notificationService.getNotifications(10L, false, 0, 20)).thenReturn(pageDto);

        MvcResult result = mockMvc.perform(get("/api/v1/notifications")
                        .with(authentication(authFor(student))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode first = root.get("items").get(0);
        assertThat(first.get("id").asLong()).isEqualTo(2L);
        assertThat(first.get("requestId").asLong()).isEqualTo(42L);
        assertThat(first.get("notificationType").asString()).isEqualTo("REQUEST_APPROVED");
        assertThat(first.has("isRead")).isTrue();
        assertThat(first.has("read")).isFalse();
        assertThat(first.get("isRead").asBoolean()).isFalse();
        assertThat(first.get("readAt").isNull()).isTrue();
        assertThat(first.get("createdAt").asString()).isEqualTo(createdAt.toString());

        JsonNode second = root.get("items").get(1);
        assertThat(second.get("requestId").isNull()).isTrue();
        assertThat(second.has("isRead")).isTrue();
        assertThat(second.has("read")).isFalse();
        assertThat(second.get("isRead").asBoolean()).isTrue();
        assertThat(second.get("readAt").asString()).isEqualTo(readAt.toString());

        verify(notificationService).getNotifications(10L, false, 0, 20);
    }

    @Test
    void markAsReadShouldSerializeIsReadAndTimestamps() throws Exception {
        AuthenticatedUserPrincipal student = principal(10L, RoleCode.STUDENT);
        Instant createdAt = Instant.parse("2026-12-19T07:00:00Z");
        Instant readAt = Instant.parse("2026-12-19T08:00:00Z");
        NotificationDto dto = new NotificationDto(
                5L, 77L, NotificationType.REQUEST_REJECTED, "Отклонено", "Причина", true, readAt, createdAt);

        when(notificationService.markAsRead(5L, 10L)).thenReturn(dto);

        MvcResult result = mockMvc.perform(patch("/api/v1/notifications/5/read")
                        .with(authentication(authFor(student))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("id").asLong()).isEqualTo(5L);
        assertThat(body.get("requestId").asLong()).isEqualTo(77L);
        assertThat(body.get("notificationType").asString()).isEqualTo("REQUEST_REJECTED");
        assertThat(body.has("isRead")).isTrue();
        assertThat(body.has("read")).isFalse();
        assertThat(body.get("isRead").asBoolean()).isTrue();
        assertThat(body.get("readAt").asString()).isEqualTo(readAt.toString());
        assertThat(body.get("createdAt").asString()).isEqualTo(createdAt.toString());
    }

    @Test
    void markAllAsReadShouldSerializeUpdatedCountAndReadAt() throws Exception {
        AuthenticatedUserPrincipal student = principal(10L, RoleCode.STUDENT);
        Instant readAt = Instant.parse("2026-12-19T08:15:00Z");
        when(notificationService.markAllAsRead(10L)).thenReturn(new MarkAllNotificationsReadResponse(3, readAt));

        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .with(authentication(authFor(student))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedCount").value(3))
                .andExpect(jsonPath("$.readAt").value(readAt.toString()));
    }

    @Test
    void getNotificationsShouldRejectInvalidQueryParametersWith400() throws Exception {
        AuthenticatedUserPrincipal student = principal(10L, RoleCode.STUDENT);

        mockMvc.perform(get("/api/v1/notifications")
                        .with(authentication(authFor(student)))
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/notifications")
                        .with(authentication(authFor(student)))
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/notifications")
                        .with(authentication(authFor(student)))
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/notifications")
                        .with(authentication(authFor(student)))
                        .param("unreadOnly", "invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(notificationService);
    }

    private static AuthenticatedUserPrincipal principal(Long id, RoleCode roleCode) {
        return new AuthenticatedUserPrincipal(
                id,
                roleCode.name().toLowerCase() + "@handoff.local",
                "Test " + roleCode.name(),
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, null, Instant.now().minusSeconds(60), null))
        );
    }

    private static Authentication authFor(AuthenticatedUserPrincipal principal) {
        return UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                principal.toAuthorities()
        );
    }
}
