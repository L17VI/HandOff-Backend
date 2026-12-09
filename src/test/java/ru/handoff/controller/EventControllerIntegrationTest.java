package ru.handoff.controller;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EventControllerIntegrationTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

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
    private EventRepository eventRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private EntityManager entityManager;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String ephemeralSecret = Base64.getEncoder().encodeToString(keyBytes);
        registry.add("app.jwt.secret", () -> ephemeralSecret);
    }

    @Test
    void securityMatrixShouldEnforce401AndRolePermissionsOnAllFourEventEndpoints() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        EventEntity existingEvent = persistEvent(
                "Sec Matrix Event",
                EventType.INTERNAL,
                "Корпус D",
                "Описание",
                Instant.parse("2026-12-10T09:00:00Z"),
                Instant.parse("2026-12-10T18:00:00Z"),
                admin.getId()
        );
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, existingEvent.getId());
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String eventBodyJson = objectMapper.writeValueAsString(Map.of(
                "title", "Security Event " + UUID.randomUUID(),
                "eventType", "INTERNAL",
                "venue", "Корпус D",
                "startDate", "2026-12-15T09:00:00Z",
                "endDate", "2026-12-15T18:00:00Z"
        ));

        // 1. Unauthenticated -> 401 on all 4 endpoints
        mockMvc.perform(get("/api/v1/events"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/events/{id}", existingEvent.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBodyJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(put("/api/v1/events/{id}", existingEvent.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBodyJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT & EVENT_CURATOR -> 200 on GET, strictly 403 on POST & PUT
        for (String token : List.of(studentToken, eventCuratorToken)) {
            mockMvc.perform(get("/api/v1/events")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/events/{id}", existingEvent.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(existingEvent.getId()));
            mockMvc.perform(post("/api/v1/events")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(eventBodyJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(put("/api/v1/events/{id}", existingEvent.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(eventBodyJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. CURATOR & ADMIN -> full access (200/201) on GET, POST, PUT
        for (String staffToken : List.of(curatorToken, adminToken)) {
            mockMvc.perform(get("/api/v1/events")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/events/{id}", existingEvent.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken))
                    .andExpect(status().isOk());

            MvcResult createResult = mockMvc.perform(post("/api/v1/events")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(eventBodyJson))
                    .andExpect(status().isCreated())
                    .andReturn();
            long createdId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asLong();

            mockMvc.perform(put("/api/v1/events/{id}", createdId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(eventBodyJson))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(createdId));
        }
    }

    @Test
    void createUpdateGetByIdShouldValidateNormalizeAndPreserveCreatorAuditFields() throws Exception {
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        // POST with optional/whitespace venue & description, calendar dates YYYY-MM-DD, and spoofed createdByUserId
        Map<String, Object> createPayload = new LinkedHashMap<>();
        createPayload.put("title", "  День открытых дверей  ");
        createPayload.put("eventType", "INTERNAL");
        createPayload.put("venue", "   ");
        createPayload.put("description", "");
        createPayload.put("startDate", "2026-12-10");
        createPayload.put("endDate", "2026-12-10");
        createPayload.put("createdByUserId", 999999L);

        MvcResult createdResult = mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createPayload)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.title").value("День открытых дверей"))
                .andExpect(jsonPath("$.eventType").value("INTERNAL"))
                .andExpect(jsonPath("$.venue").value(nullValue()))
                .andExpect(jsonPath("$.description").value(nullValue()))
                .andExpect(jsonPath("$.startDate").value("2026-12-10T09:00:00Z"))
                .andExpect(jsonPath("$.endDate").value("2026-12-10T18:00:00Z"))
                .andExpect(jsonPath("$.createdByUserId").value(curator.getId()))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createdResult.getResponse().getContentAsString());
        assertThat(createdJson.has("createdAt")).isFalse();
        long eventId = createdJson.get("id").asLong();

        // POST with explicit ISO 8601 offset timestamps and null venue
        Map<String, Object> offsetPayload = new LinkedHashMap<>();
        offsetPayload.put("title", "Выставка");
        offsetPayload.put("eventType", "EXTERNAL");
        offsetPayload.put("venue", null);
        offsetPayload.put("description", "  Выездная экспозиция  ");
        offsetPayload.put("startDate", "2026-12-11T19:00:00+10:00");
        offsetPayload.put("endDate", "2026-12-12T04:00:00+10:00");

        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(offsetPayload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venue").value(nullValue()))
                .andExpect(jsonPath("$.description").value("Выездная экспозиция"))
                .andExpect(jsonPath("$.startDate").value("2026-12-11T09:00:00Z"))
                .andExpect(jsonPath("$.endDate").value("2026-12-11T18:00:00Z"))
                .andExpect(jsonPath("$.createdByUserId").value(admin.getId()));

        // GET /events/{id} -> 200 and 404
        mockMvc.perform(get("/api/v1/events/{id}", eventId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId))
                .andExpect(jsonPath("$.createdByUserId").value(curator.getId()));

        mockMvc.perform(get("/api/v1/events/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Capture original createdAt before update by another staff user
        entityManager.flush();
        entityManager.clear();
        Instant originalCreatedAt = eventRepository.findById(eventId).orElseThrow().getCreatedAt();

        // PUT /events/{id} by ADMIN preserves curator's createdByUserId and original createdAt
        mockMvc.perform(put("/api/v1/events/{id}", eventId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Обновлённый день открытых дверей",
                                "eventType", "EXTERNAL",
                                "venue", "  Артэтаж  ",
                                "description", "  Новая программа  ",
                                "startDate", "2026-12-10T10:00:00Z",
                                "endDate", "2026-12-10T20:00:00Z"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId))
                .andExpect(jsonPath("$.title").value("Обновлённый день открытых дверей"))
                .andExpect(jsonPath("$.eventType").value("EXTERNAL"))
                .andExpect(jsonPath("$.venue").value("Артэтаж"))
                .andExpect(jsonPath("$.description").value("Новая программа"))
                .andExpect(jsonPath("$.startDate").value("2026-12-10T10:00:00Z"))
                .andExpect(jsonPath("$.endDate").value("2026-12-10T20:00:00Z"))
                .andExpect(jsonPath("$.createdByUserId").value(curator.getId()));

        entityManager.flush();
        entityManager.clear();
        EventEntity reloaded = eventRepository.findById(eventId).orElseThrow();
        assertThat(reloaded.getCreatedByUserId()).isEqualTo(curator.getId());
        assertThat(reloaded.getCreatedAt()).isEqualTo(originalCreatedAt);

        // PUT non-existent id -> 404
        mockMvc.perform(put("/api/v1/events/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Missing",
                                "eventType", "INTERNAL",
                                "startDate", "2026-12-10",
                                "endDate", "2026-12-10"
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // 400 Bad Request validations on POST
        // endDate == startDate
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Invalid equal dates",
                                "eventType", "INTERNAL",
                                "startDate", "2026-12-10T09:00:00Z",
                                "endDate", "2026-12-10T09:00:00Z"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // endDate < startDate
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Invalid reversed dates",
                                "eventType", "INTERNAL",
                                "startDate", "2026-12-10T19:00:00Z",
                                "endDate", "2026-12-10"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Blank title
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "   ",
                                "eventType", "INTERNAL",
                                "startDate", "2026-12-10",
                                "endDate", "2026-12-10"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.title").isNotEmpty());

        // Venue > 255
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Long venue",
                                "eventType", "INTERNAL",
                                "venue", "V".repeat(256),
                                "startDate", "2026-12-10",
                                "endDate", "2026-12-10"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.venue").isNotEmpty());

        // Invalid date format (no timezone, non-existent date, garbage)
        for (String badDate : List.of("2026-12-10T09:00:00", "2026-02-30", "garbage")) {
            mockMvc.perform(post("/api/v1/events")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "title", "Bad date",
                                    "eventType", "INTERNAL",
                                    "startDate", badDate,
                                    "endDate", "2026-12-10"
                            ))))
                    .andExpect(status().isBadRequest());
        }

        // Invalid eventType
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Bad enum",
                                "eventType", "UNKNOWN_TYPE",
                                "startDate", "2026-12-10",
                                "endDate", "2026-12-10"
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listEventsShouldSortByStartDateAndIdAndFilterByOverlapAndType() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        // Isolated far-future window so any dev seed events do not interfere with date-bounded assertions
        EventEntity beforeWindow = persistEvent(
                "Before", EventType.INTERNAL, null, null,
                Instant.parse("2035-05-01T09:00:00Z"), Instant.parse("2035-05-09T23:59:59Z"), admin.getId());
        EventEntity overlapStart = persistEvent(
                "Overlap Start", EventType.INTERNAL, null, null,
                Instant.parse("2035-05-09T10:00:00Z"), Instant.parse("2035-05-10T01:00:00Z"), admin.getId());
        EventEntity insideSameStart1 = persistEvent(
                "Inside Same 1", EventType.EXTERNAL, null, null,
                Instant.parse("2035-05-10T09:00:00Z"), Instant.parse("2035-05-10T18:00:00Z"), admin.getId());
        EventEntity insideSameStart2 = persistEvent(
                "Inside Same 2", EventType.INTERNAL, null, null,
                Instant.parse("2035-05-10T09:00:00Z"), Instant.parse("2035-05-11T18:00:00Z"), admin.getId());
        EventEntity overlapEndLate = persistEvent(
                "Overlap End Late", EventType.EXTERNAL, null, null,
                Instant.parse("2035-05-12T23:59:59.999999Z"), Instant.parse("2035-05-13T18:00:00Z"), admin.getId());
        EventEntity spanning = persistEvent(
                "Spanning", EventType.INTERNAL, null, null,
                Instant.parse("2035-05-01T00:00:00Z"), Instant.parse("2035-05-20T00:00:00Z"), admin.getId());
        EventEntity nextDayMidnight = persistEvent(
                "Next Day Midnight", EventType.INTERNAL, null, null,
                Instant.parse("2035-05-13T00:00:00Z"), Instant.parse("2035-05-13T18:00:00Z"), admin.getId());

        entityManager.flush();
        entityManager.clear();

        // Full list sorted by startDate ASC, id ASC
        MvcResult allResult = mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode allJson = objectMapper.readTree(allResult.getResponse().getContentAsString());
        assertSortedByStartDateThenId(allJson);
        assertThat(extractIds(allJson)).containsSubsequence(
                spanning.getId(),
                beforeWindow.getId(),
                overlapStart.getId(),
                insideSameStart1.getId(),
                insideSameStart2.getId(),
                overlapEndLate.getId(),
                nextDayMidnight.getId()
        );

        // Date-only overlap filter [2035-05-10, 2035-05-12]:
        // Must include spanning, overlapStart, insideSameStart1, insideSameStart2, overlapEndLate (23:59:59Z on May 12),
        // and MUST EXCLUDE beforeWindow and nextDayMidnight (00:00:00Z on May 13).
        MvcResult rangeResult = mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("dateFrom", "2035-05-10")
                        .param("dateTo", "2035-05-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andReturn();
        List<Long> rangeIds = extractIds(objectMapper.readTree(rangeResult.getResponse().getContentAsString()));
        assertThat(rangeIds).containsExactly(
                spanning.getId(),
                overlapStart.getId(),
                insideSameStart1.getId(),
                insideSameStart2.getId(),
                overlapEndLate.getId()
        );

        // Combined eventType + overlap filter
        MvcResult externalRangeResult = mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("dateFrom", "2035-05-10")
                        .param("dateTo", "2035-05-12")
                        .param("eventType", "EXTERNAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andReturn();
        assertThat(extractIds(objectMapper.readTree(externalRangeResult.getResponse().getContentAsString())))
                .containsExactly(insideSameStart1.getId(), overlapEndLate.getId());

        // Single-day filter dateFrom=2035-05-12&dateTo=2035-05-12 must still capture 23:59:59Z on May 12 and exclude May 13 00:00:00Z
        MvcResult singleDayResult = mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("dateFrom", "2035-05-12")
                        .param("dateTo", "2035-05-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andReturn();
        assertThat(extractIds(objectMapper.readTree(singleDayResult.getResponse().getContentAsString())))
                .containsExactly(spanning.getId(), overlapEndLate.getId());

        // dateTo < dateFrom -> 400
        mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("dateFrom", "2035-05-12")
                        .param("dateTo", "2035-05-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Invalid query params -> 400
        mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("dateFrom", "2035-05-10T09:00:00"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("eventType", "INVALID"))
                .andExpect(status().isBadRequest());
    }

    private EventEntity persistEvent(
            String title,
            EventType eventType,
            String venue,
            String description,
            Instant startDate,
            Instant endDate,
            Long createdByUserId
    ) {
        EventEntity entity = new EventEntity();
        entity.setTitle(title);
        entity.setEventType(eventType);
        entity.setVenue(venue);
        entity.setDescription(description);
        entity.setStartDate(startDate);
        entity.setEndDate(endDate);
        entity.setCreatedByUserId(createdByUserId);
        return eventRepository.saveAndFlush(entity);
    }

    private UserEntity persistUserWithRole(RoleCode roleCode, Long eventId) {
        UserEntity user = new UserEntity();
        user.setEmail(roleCode.name().toLowerCase() + "-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Test " + roleCode.name());
        user.setTrusted(false);
        user.setActive(true);
        UserEntity savedUser = userRepository.saveAndFlush(user);

        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(savedUser);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(Instant.now().minus(1, ChronoUnit.HOURS));
        userRoleRepository.saveAndFlush(grant);

        return savedUser;
    }

    private static List<Long> extractIds(JsonNode arrayNode) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            ids.add(node.get("id").asLong());
        }
        return ids;
    }

    private static void assertSortedByStartDateThenId(JsonNode arrayNode) {
        Instant prevStart = null;
        long prevId = Long.MIN_VALUE;
        for (JsonNode node : arrayNode) {
            Instant start = Instant.parse(node.get("startDate").asString());
            long id = node.get("id").asLong();
            if (prevStart != null) {
                assertThat(start).isAfterOrEqualTo(prevStart);
                if (start.equals(prevStart)) {
                    assertThat(id).isGreaterThan(prevId);
                }
            }
            prevStart = start;
            prevId = id;
        }
    }
}
