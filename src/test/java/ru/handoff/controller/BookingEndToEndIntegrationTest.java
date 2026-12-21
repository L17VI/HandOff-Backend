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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.service.RequestLifecycleMaintenanceService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
class BookingEndToEndIntegrationTest {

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
    private RequestLifecycleMaintenanceService maintenanceService;

    private final List<Long> createdRequestIds = new ArrayList<>();
    private final List<Long> createdRecommendationIds = new ArrayList<>();
    private final List<Long> createdUnitIds = new ArrayList<>();
    private final List<Long> createdModelIds = new ArrayList<>();
    private final List<Long> createdCategoryIds = new ArrayList<>();
    private final List<Long> createdStorageIds = new ArrayList<>();
    private final List<Long> createdEventIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @AfterEach
    void cleanup() {
        deleteByIds("DELETE FROM notifications WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM notifications WHERE user_id = ?", createdUserIds);
        deleteByIds("DELETE FROM return_issues WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM request_extensions WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM request_item_units WHERE request_item_id IN (SELECT id FROM request_items WHERE request_id = ?)", createdRequestIds);
        deleteByIds("DELETE FROM request_items WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM requests WHERE id = ?", createdRequestIds);
        createdRequestIds.clear();

        deleteByIds("DELETE FROM equipment_recommendations WHERE id = ?", createdRecommendationIds);
        createdRecommendationIds.clear();
        deleteByIds("DELETE FROM equipment_units WHERE id = ?", createdUnitIds);
        createdUnitIds.clear();
        deleteByIds("DELETE FROM equipment_models WHERE id = ?", createdModelIds);
        createdModelIds.clear();
        deleteByIds("DELETE FROM equipment_categories WHERE id = ?", createdCategoryIds);
        createdCategoryIds.clear();
        deleteByIds("DELETE FROM storage_locations WHERE id = ?", createdStorageIds);
        createdStorageIds.clear();
        deleteByIds("DELETE FROM events WHERE id = ?", createdEventIds);
        createdEventIds.clear();
        deleteByIds("DELETE FROM user_roles WHERE user_id = ? OR assigned_by_id = ?", createdUserIds, true);
        deleteByIds("DELETE FROM users WHERE id = ?", createdUserIds);
        createdUserIds.clear();
    }

    @Test
    void fullHappyPathFromCatalogToVerifiedReturn() throws Exception {
        Fixture fixture = bootstrapFixture();

        // Student verifies profile and catalog before booking.
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(fixture.studentEmail()))
                .andExpect(jsonPath("$.isTrusted").value(false));

        MvcResult catalogBefore = mockMvc.perform(get("/api/v1/equipment-models")
                        .param("search", fixture.primaryModelName())
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(fixture.primaryModelId()))
                .andExpect(jsonPath("$[0].availableUnitsCount").value(1))
                .andReturn();
        assertThat(catalogBefore.getResponse().getContentAsString()).doesNotContain(fixture.boxNumber());

        mockMvc.perform(get("/api/v1/equipment-models/{id}", fixture.primaryModelId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations[0].recommendedModelId").value(fixture.recommendedModelId()));

        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(5);
        Instant end = start.plus(Duration.ofHours(4));
        Long requestId = createRequest(fixture, start, end);

        // Curator receives NEW_REQUEST notification, marks it read, and approves request.
        JsonNode curatorNotifications = getNotifications(fixture.curatorToken(), true);
        JsonNode newRequestNotif = findNotification(curatorNotifications, requestId, "NEW_REQUEST");
        assertThat(newRequestNotif).isNotNull();

        mockMvc.perform(patch("/api/v1/notifications/{id}/read", newRequestNotif.get("id").asLong())
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isRead").value(true));

        mockMvc.perform(post("/api/v1/requests/{id}/approve", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value(fixture.boxNumber()));

        // Student sees REQUEST_APPROVED and boxNumber.
        JsonNode studentApprovedNotifs = getNotifications(fixture.studentToken(), true);
        assertThat(findNotification(studentApprovedNotifs, requestId, "REQUEST_APPROVED")).isNotNull();

        mockMvc.perform(get("/api/v1/requests/{id}", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value(fixture.boxNumber()));

        // Pickup -> ISSUED.
        mockMvc.perform(post("/api/v1/requests/{id}/pickup", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        // Extension request -> Curator approves -> EXTENSION_DECISION notification.
        Instant extendedEnd = end.plus(Duration.ofHours(2));
        JsonNode extCreated = postJson(
                "/api/v1/requests/" + requestId + "/extensions",
                fixture.studentToken(),
                Map.of("newEndDate", extendedEnd.toString(), "reason", "Нужно ещё два часа для тестирования"),
                201
        );
        Long extensionId = extCreated.get("extensions").get(0).get("id").asLong();

        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/approve", requestId, extensionId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasPendingExtension").value(false));

        JsonNode extNotifs = getNotifications(fixture.studentToken(), true);
        assertThat(findNotification(extNotifs, requestId, "EXTENSION_DECISION")).isNotNull();

        // Return without issues -> appears in needsReturnVerification=true.
        mockMvc.perform(post("/api/v1/requests/{id}/return", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("hasIssues", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.isReturnVerified").value(false));

        MvcResult needsVerification = mockMvc.perform(get("/api/v1/requests")
                        .param("needsReturnVerification", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(containsRequestId(objectMapper.readTree(needsVerification.getResponse().getContentAsString()), requestId))
                .isTrue();

        // Verify return complete -> catalog availableUnitsCount == 1 again.
        mockMvc.perform(post("/api/v1/requests/{id}/verify-return", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("isComplete", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.isReturnVerified").value(true));

        mockMvc.perform(get("/api/v1/equipment-models")
                        .param("search", fixture.primaryModelName())
                        .param("startDate", start.toString())
                        .param("endDate", extendedEnd.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].availableUnitsCount").value(1));
    }

    @Test
    void disputeFlowAndAdminIssueResolution() throws Exception {
        Fixture fixture = bootstrapFixture();
        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(5);
        Instant end = start.plus(Duration.ofHours(3));
        Long requestId = createRequest(fixture, start, end);

        mockMvc.perform(post("/api/v1/requests/{id}/approve", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/requests/{id}/pickup", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        mockMvc.perform(post("/api/v1/requests/{id}/return", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("hasIssues", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));

        JsonNode disputeResult = postJson(
                "/api/v1/requests/" + requestId + "/verify-return",
                fixture.curatorToken(),
                Map.of(
                        "isComplete", false,
                        "issues", List.of(Map.of(
                                "unitId", fixture.unitId(),
                                "issueType", "MISSING_PART",
                                "description", "Отсутствует пульт ДУ",
                                "photoUrls", List.of()
                        ))
                ),
                200
        );
        assertThat(disputeResult.get("status").asString()).isEqualTo("DISPUTE");
        Long issueId = disputeResult.get("returnIssues").get(0).get("id").asLong();

        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", requestId, issueId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.adminToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isResolved", true,
                                "resolutionNotes", "Студент вернул пульт"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.returnIssues[0].isResolved").value(true))
                .andExpect(jsonPath("$.statusHistory[?(@.fromStatus=='DISPUTE' && @.toStatus=='RETURNED')]", hasSize(1)));
    }

    @Test
    void schedulerMarksOverdueAndApprovedExtensionRestoresIssued() throws Exception {
        Fixture fixture = bootstrapFixture();
        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(5);
        Instant end = start.plus(Duration.ofHours(3));
        Long requestId = createRequest(fixture, start, end);

        mockMvc.perform(post("/api/v1/requests/{id}/approve", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/requests/{id}/pickup", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk());

        // Move booking window into the past to trigger overdue scheduler.
        Instant pastStart = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(Duration.ofDays(2));
        Instant pastEnd = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(Duration.ofHours(1));
        jdbcTemplate.update(
                "UPDATE requests SET start_date = ?, end_date = ? WHERE id = ?",
                Timestamp.from(pastStart),
                Timestamp.from(pastEnd),
                requestId
        );

        int transitioned = maintenanceService.processOverdueRequests();
        assertThat(transitioned).isGreaterThanOrEqualTo(1);

        mockMvc.perform(get("/api/v1/requests/{id}", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.studentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OVERDUE"));

        assertThat(findNotification(getNotifications(fixture.studentToken(), false), requestId, "OVERDUE_ALERT"))
                .isNotNull();
        assertThat(findNotification(getNotifications(fixture.curatorToken(), false), requestId, "OVERDUE_ALERT"))
                .isNotNull();

        Instant newFutureEnd = Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(Duration.ofHours(6));
        JsonNode extCreated = postJson(
                "/api/v1/requests/" + requestId + "/extensions",
                fixture.studentToken(),
                Map.of("newEndDate", newFutureEnd.toString(), "reason", "Продление после просрочки"),
                201
        );
        Long extensionId = extCreated.get("extensions").get(0).get("id").asLong();

        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/approve", requestId, extensionId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixture.curatorToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));
    }

    private Fixture bootstrapFixture() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String adminPassword = randomPassword();
        UserEntity admin = new UserEntity();
        admin.setEmail("e2e-admin-" + suffix + "@handoff.local");
        admin.setPasswordHash(passwordEncoder.encode(adminPassword));
        admin.setFullName("E2E Admin");
        admin.setTrusted(false);
        admin.setActive(true);
        admin = userRepository.saveAndFlush(admin);
        createdUserIds.add(admin.getId());

        RoleEntity adminRole = roleRepository.findByCode(RoleCode.ADMIN).orElseThrow();
        UserRoleEntity adminGrant = new UserRoleEntity();
        adminGrant.setUser(admin);
        adminGrant.setRole(adminRole);
        adminGrant.setValidFrom(Instant.now().minus(Duration.ofHours(1)));
        userRoleRepository.saveAndFlush(adminGrant);

        String adminToken = login(admin.getEmail(), adminPassword);

        String studentEmail = "e2e-student-" + suffix + "@handoff.local";
        String studentPassword = randomPassword();
        JsonNode studentJson = postJson("/api/v1/users", adminToken, Map.of(
                "email", studentEmail,
                "password", studentPassword,
                "fullName", "E2E Student " + suffix,
                "phoneOrTelegram", "@e2e_student_" + suffix,
                "isTrusted", false,
                "roleCode", "STUDENT"
        ), 201);
        createdUserIds.add(studentJson.get("id").asLong());

        String curatorEmail = "e2e-curator-" + suffix + "@handoff.local";
        String curatorPassword = randomPassword();
        JsonNode curatorJson = postJson("/api/v1/users", adminToken, Map.of(
                "email", curatorEmail,
                "password", curatorPassword,
                "fullName", "E2E Curator " + suffix,
                "phoneOrTelegram", "@e2e_curator_" + suffix,
                "isTrusted", false,
                "roleCode", "CURATOR"
        ), 201);
        createdUserIds.add(curatorJson.get("id").asLong());

        Instant eventStart = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(Duration.ofHours(1));
        Instant eventEnd = eventStart.plus(Duration.ofDays(5));
        JsonNode eventJson = postJson("/api/v1/events", adminToken, Map.of(
                "title", "E2E Event " + suffix,
                "eventType", "INTERNAL",
                "venue", "Корпус D",
                "startDate", eventStart.toString(),
                "endDate", eventEnd.toString()
        ), 201);
        Long eventId = eventJson.get("id").asLong();
        createdEventIds.add(eventId);

        String boxNumber = "SECRET-BOX-" + suffix;
        JsonNode storageJson = postJson("/api/v1/storage-locations", adminToken, Map.of(
                "locationType", "AUDITORIUM",
                "building", "Корпус D",
                "room", "D401",
                "sector", "Сектор E2E",
                "boxNumber", boxNumber
        ), 201);
        Long storageId = storageJson.get("id").asLong();
        createdStorageIds.add(storageId);

        JsonNode categoryJson = postJson("/api/v1/categories", adminToken, Map.of(
                "code", "E2E_CAT_" + suffix.toUpperCase(),
                "name", "E2E Category " + suffix
        ), 201);
        Long categoryId = categoryJson.get("id").asLong();
        createdCategoryIds.add(categoryId);

        String primaryModelName = "E2E-Projector-" + suffix;
        JsonNode primaryModelJson = postJson("/api/v1/equipment-models", adminToken, Map.of(
                "name", primaryModelName,
                "categoryId", categoryId,
                "minAdvanceHoursOverride", 0,
                "maxBookingDaysOverride", 14
        ), 201);
        Long primaryModelId = primaryModelJson.get("id").asLong();
        createdModelIds.add(primaryModelId);

        JsonNode recommendedModelJson = postJson("/api/v1/equipment-models", adminToken, Map.of(
                "name", "E2E-Cable-" + suffix,
                "categoryId", categoryId,
                "minAdvanceHoursOverride", 0
        ), 201);
        Long recommendedModelId = recommendedModelJson.get("id").asLong();
        createdModelIds.add(recommendedModelId);

        JsonNode unitJson = postJson("/api/v1/equipment-units", adminToken, Map.of(
                "modelId", primaryModelId,
                "inventoryNumber", "E2E-INV-" + suffix,
                "ownerInfo", "UNIVERSITY",
                "requiresUniversityPass", false,
                "conditionStatus", "WORKING",
                "storageLocationId", storageId
        ), 201);
        Long unitId = unitJson.get("id").asLong();
        createdUnitIds.add(unitId);

        JsonNode recJson = postJson("/api/v1/recommendations", adminToken, Map.of(
                "sourceModelId", primaryModelId,
                "recommendedModelId", recommendedModelId,
                "recommendedQuantity", 1,
                "isMandatoryHint", true,
                "note", "E2E recommendation"
        ), 201);
        createdRecommendationIds.add(recJson.get("id").asLong());

        String studentToken = login(studentEmail, studentPassword);
        String curatorToken = login(curatorEmail, curatorPassword);
        return new Fixture(
                adminToken,
                curatorToken,
                studentToken,
                studentEmail,
                eventId,
                primaryModelId,
                primaryModelName,
                recommendedModelId,
                unitId,
                boxNumber
        );
    }

    private Long createRequest(Fixture fixture, Instant start, Instant end) throws Exception {
        JsonNode created = postJson("/api/v1/requests", fixture.studentToken(), Map.of(
                "eventId", fixture.eventId(),
                "purpose", "E2E test booking",
                "usageLocation", "Ауд. D412",
                "usageBuilding", "Корпус D",
                "usageLocationType", "UNIVERSITY_BUILDING",
                "startDate", start.toString(),
                "endDate", end.toString(),
                "items", List.of(Map.of("modelId", fixture.primaryModelId(), "quantity", 1))
        ), 201);
        assertThat(created.get("status").asString()).isEqualTo("PENDING");
        assertThat(created.get("items").get(0).get("assignedUnits")).isEmpty();
        Long requestId = created.get("id").asLong();
        createdRequestIds.add(requestId);
        return requestId;
    }

    private String login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private JsonNode postJson(String path, String token, Object payload, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getNotifications(String token, boolean unreadOnly) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/notifications")
                        .param("unreadOnly", String.valueOf(unreadOnly))
                        .param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("items");
    }

    private static JsonNode findNotification(JsonNode items, Long requestId, String type) {
        for (JsonNode item : items) {
            if (item.get("requestId") != null
                    && !item.get("requestId").isNull()
                    && item.get("requestId").asLong() == requestId
                    && type.equals(item.get("notificationType").asString())) {
                return item;
            }
        }
        return null;
    }

    private static boolean containsRequestId(JsonNode requestsArray, Long requestId) {
        for (JsonNode item : requestsArray) {
            if (item.get("id").asLong() == requestId) {
                return true;
            }
        }
        return false;
    }

    private void deleteByIds(String sql, List<Long> ids) {
        deleteByIds(sql, ids, false);
    }

    private void deleteByIds(String sql, List<Long> ids, boolean doubleParam) {
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String expanded = sql.replace("?", "(" + placeholders + ")");
        if (doubleParam) {
            List<Object> params = new ArrayList<>(ids.size() * 2);
            params.addAll(ids);
            params.addAll(ids);
            jdbcTemplate.update(expanded.replace("= (", "IN ("), params.toArray());
        } else {
            jdbcTemplate.update(expanded.replace("= (", "IN ("), ids.toArray());
        }
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String randomPassword() {
        return "E2e-" + UUID.randomUUID();
    }

    private record Fixture(
            String adminToken,
            String curatorToken,
            String studentToken,
            String studentEmail,
            Long eventId,
            Long primaryModelId,
            String primaryModelName,
            Long recommendedModelId,
            Long unitId,
            String boxNumber
    ) {
    }
}
