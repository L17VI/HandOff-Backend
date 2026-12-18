package ru.handoff.controller;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.NotificationRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NotificationControllerIntegrationTest {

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
    private NotificationRepository notificationRepository;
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
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @Test
    void eachRoleShouldSeeOnlyOwnNotificationsOrderedByCreatedAtDescIdDesc() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity student = persistUser(true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity curator = persistUser(true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity admin = persistUser(true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);

        Long eventId = persistEvent(admin.getId(), now);
        UserEntity eventCurator = persistUser(true);
        assignRole(eventCurator, RoleCode.EVENT_CURATOR, eventId, now.minus(1, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS));

        RequestEntity studentRequest = persistRequest(student, now);

        NotificationEntity sOld = persistNotification(
                student, studentRequest, NotificationType.NEW_REQUEST, "S-old", false, null, now.minus(30, ChronoUnit.MINUTES));
        NotificationEntity sTieFirst = persistNotification(
                student, null, NotificationType.RETURN_REMINDER, "S-tie-1", true, now.minus(5, ChronoUnit.MINUTES), now.minus(10, ChronoUnit.MINUTES));
        NotificationEntity sTieSecond = persistNotification(
                student, studentRequest, NotificationType.REQUEST_APPROVED, "S-tie-2", false, null, now.minus(10, ChronoUnit.MINUTES));

        NotificationEntity cOnly = persistNotification(
                curator, studentRequest, NotificationType.NEW_REQUEST, "C-only", false, null, now.minus(2, ChronoUnit.MINUTES));
        NotificationEntity aOnly = persistNotification(
                admin, studentRequest, NotificationType.NEW_REQUEST, "A-only", false, null, now.minus(1, ChronoUnit.MINUTES));
        NotificationEntity ecOnly = persistNotification(
                eventCurator, studentRequest, NotificationType.OVERDUE_ALERT, "EC-only", false, null, now);

        entityManager.flush();
        entityManager.clear();

        // Student sees only own notifications, sorted created_at DESC, id DESC
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.unreadCount").value(2))
                .andExpect(jsonPath("$.items[0].id").value(sTieSecond.getId()))
                .andExpect(jsonPath("$.items[0].requestId").value(studentRequest.getId()))
                .andExpect(jsonPath("$.items[0].isRead").value(false))
                .andExpect(jsonPath("$.items[1].id").value(sTieFirst.getId()))
                .andExpect(jsonPath("$.items[1].requestId").isEmpty())
                .andExpect(jsonPath("$.items[1].isRead").value(true))
                .andExpect(jsonPath("$.items[2].id").value(sOld.getId()));

        // Curator sees only own notification
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(curator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(cOnly.getId()))
                .andExpect(jsonPath("$.unreadCount").value(1));

        // Admin sees only own notification (does not leak student/curator notifications)
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(aOnly.getId()))
                .andExpect(jsonPath("$.unreadCount").value(1));

        // Event curator sees only own notification
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(eventCurator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(ecOnly.getId()))
                .andExpect(jsonPath("$.unreadCount").value(1));
    }

    @Test
    void unreadOnlyAndPaginationShouldWorkAccurately() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity student = persistUser(true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        NotificationEntity n1 = persistNotification(
                student, null, NotificationType.RETURN_REMINDER, "N1", false, null, now.minus(40, ChronoUnit.MINUTES));
        NotificationEntity n2 = persistNotification(
                student, null, NotificationType.REQUEST_APPROVED, "N2", true, now.minus(20, ChronoUnit.MINUTES), now.minus(30, ChronoUnit.MINUTES));
        NotificationEntity n3 = persistNotification(
                student, null, NotificationType.EXTENSION_DECISION, "N3", false, null, now.minus(20, ChronoUnit.MINUTES));
        NotificationEntity n4 = persistNotification(
                student, null, NotificationType.OVERDUE_ALERT, "N4", false, null, now.minus(10, ChronoUnit.MINUTES));

        entityManager.flush();
        entityManager.clear();

        // Page 0, size 2 (all)
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(student))
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.unreadCount").value(3))
                .andExpect(jsonPath("$.items[0].id").value(n4.getId()))
                .andExpect(jsonPath("$.items[1].id").value(n3.getId()));

        // Page 1, size 2 (all)
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(student))
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.items[0].id").value(n2.getId()))
                .andExpect(jsonPath("$.items[1].id").value(n1.getId()));

        // Unread only filters out n2 while unreadCount remains 3
        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(student))
                        .param("unreadOnly", "true")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.unreadCount").value(3))
                .andExpect(jsonPath("$.items[0].id").value(n4.getId()))
                .andExpect(jsonPath("$.items[1].id").value(n3.getId()));
    }

    @Test
    void markAsReadShouldPersistAndBeIdempotentAndEnforceStrictIdorEvenForAdmin() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity owner = persistUser(true);
        assignRole(owner, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity otherStudent = persistUser(true);
        assignRole(otherStudent, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity admin = persistUser(true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);

        NotificationEntity notification = persistNotification(
                owner, null, NotificationType.REQUEST_APPROVED, "Mine", false, null, now.minus(5, ChronoUnit.MINUTES));

        entityManager.flush();
        entityManager.clear();

        // Another student -> 403
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", notification.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherStudent)))
                .andExpect(status().isForbidden());

        // Even ADMIN -> 403 on foreign notification
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", notification.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isForbidden());

        // DB row must remain untouched after denied calls
        NotificationEntity afterDenied = notificationRepository.findById(notification.getId()).orElseThrow();
        assertThat(afterDenied.isRead()).isFalse();
        assertThat(afterDenied.getReadAt()).isNull();

        // Non-existent notification -> 404
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", Long.MAX_VALUE / 2)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isNotFound());

        // Owner marks as read -> 200 and DB updated
        MvcResult firstRead = mockMvc.perform(patch("/api/v1/notifications/{id}/read", notification.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isRead").value(true))
                .andExpect(jsonPath("$.readAt").isNotEmpty())
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(firstRead.getResponse().getContentAsString());
        Instant firstReadAt = Instant.parse(firstJson.get("readAt").asString());

        entityManager.flush();
        entityManager.clear();

        NotificationEntity afterFirstRead = notificationRepository.findById(notification.getId()).orElseThrow();
        assertThat(afterFirstRead.isRead()).isTrue();
        assertThat(afterFirstRead.getReadAt()).isNotNull();

        // Repeated call is idempotent and preserves readAt
        MvcResult secondRead = mockMvc.perform(patch("/api/v1/notifications/{id}/read", notification.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isRead").value(true))
                .andReturn();

        JsonNode secondJson = objectMapper.readTree(secondRead.getResponse().getContentAsString());
        Instant secondReadAt = Instant.parse(secondJson.get("readAt").asString());
        assertThat(secondReadAt).isEqualTo(firstReadAt);
    }

    @Test
    void markAllAsReadShouldUpdateOnlyCurrentUsersUnreadNotifications() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity student = persistUser(true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity other = persistUser(true);
        assignRole(other, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        Instant existingReadAt = now.minus(1, ChronoUnit.HOURS);
        NotificationEntity alreadyRead = persistNotification(
                student, null, NotificationType.RETURN_REMINDER, "Already read", true, existingReadAt, now.minus(2, ChronoUnit.HOURS));
        NotificationEntity unread1 = persistNotification(
                student, null, NotificationType.REQUEST_APPROVED, "Unread 1", false, null, now.minus(20, ChronoUnit.MINUTES));
        NotificationEntity unread2 = persistNotification(
                student, null, NotificationType.EXTENSION_DECISION, "Unread 2", false, null, now.minus(10, ChronoUnit.MINUTES));
        NotificationEntity otherUnread = persistNotification(
                other, null, NotificationType.OVERDUE_ALERT, "Other unread", false, null, now.minus(5, ChronoUnit.MINUTES));

        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, bearer(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedCount").value(2))
                .andExpect(jsonPath("$.readAt").isNotEmpty());

        NotificationEntity reloadedAlreadyRead = notificationRepository.findById(alreadyRead.getId()).orElseThrow();
        assertThat(reloadedAlreadyRead.isRead()).isTrue();
        assertThat(reloadedAlreadyRead.getReadAt()).isEqualTo(existingReadAt);

        NotificationEntity reloadedUnread1 = notificationRepository.findById(unread1.getId()).orElseThrow();
        NotificationEntity reloadedUnread2 = notificationRepository.findById(unread2.getId()).orElseThrow();
        assertThat(reloadedUnread1.isRead()).isTrue();
        assertThat(reloadedUnread1.getReadAt()).isNotNull();
        assertThat(reloadedUnread2.isRead()).isTrue();
        assertThat(reloadedUnread2.getReadAt()).isNotNull();

        NotificationEntity reloadedOther = notificationRepository.findById(otherUnread.getId()).orElseThrow();
        assertThat(reloadedOther.isRead()).isFalse();
        assertThat(reloadedOther.getReadAt()).isNull();

        // Second call returns 0
        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, bearer(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedCount").value(0));
    }

    @Test
    void anonymousAndInactiveUsersShouldBeRejected() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity inactive = persistUser(false);
        assignRole(inactive, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        NotificationEntity notification = persistNotification(
                inactive, null, NotificationType.RETURN_REMINDER, "Inactive", false, null, now);

        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", notification.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/notifications/read-all"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, bearer(inactive)))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", notification.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(inactive)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, bearer(inactive)))
                .andExpect(status().isForbidden());
    }

    private String bearer(UserEntity user) {
        return "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail());
    }

    private UserEntity persistUser(boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("notif-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Notif Test " + UUID.randomUUID().toString().substring(0, 6));
        user.setTrusted(false);
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private void assignRole(UserEntity user, RoleCode roleCode, Long eventId, Instant validFrom, Instant validUntil) {
        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        grant.setValidUntil(validUntil);
        userRoleRepository.saveAndFlush(grant);
    }

    private Long persistEvent(Long createdByUserId, Instant now) {
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "Notif Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now.minus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(10, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private RequestEntity persistRequest(UserEntity user, Instant now) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setPurpose("Тест уведомлений " + UUID.randomUUID());
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(now.plus(1, ChronoUnit.DAYS));
        req.setEndDate(now.plus(2, ChronoUnit.DAYS));
        req.setStatus(RequestStatus.PENDING);
        return requestRepository.saveAndFlush(req);
    }

    private NotificationEntity persistNotification(
            UserEntity user,
            RequestEntity request,
            NotificationType type,
            String title,
            boolean isRead,
            Instant readAt,
            Instant createdAt
    ) {
        NotificationEntity entity = new NotificationEntity();
        entity.setUser(user);
        entity.setRequest(request);
        entity.setNotificationType(type);
        entity.setTitle(title);
        entity.setMessage("Сообщение: " + title);
        entity.setRead(isRead);
        entity.setReadAt(readAt);
        entity.setCreatedAt(createdAt);
        return notificationRepository.saveAndFlush(entity);
    }
}
