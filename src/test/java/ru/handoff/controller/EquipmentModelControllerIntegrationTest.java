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
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.TaskTypeRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EquipmentModelControllerIntegrationTest {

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
    private EquipmentCategoryRepository categoryRepository;

    @Autowired
    private TaskTypeRepository taskTypeRepository;

    @Autowired
    private EquipmentModelRepository equipmentModelRepository;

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
    void securityMatrixShouldEnforce401AndAdminOnly403OnPostAndPut() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity existingModel = new EquipmentModelEntity();
        existingModel.setName("Security Matrix Model " + UUID.randomUUID());
        existingModel.setCategory(category);
        existingModel = equipmentModelRepository.saveAndFlush(existingModel);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String createJson = objectMapper.writeValueAsString(Map.of(
                "name", "Sec Model " + UUID.randomUUID(),
                "categoryId", category.getId()
        ));
        String updateJson = objectMapper.writeValueAsString(Map.of(
                "name", "Sec Model Updated",
                "categoryId", category.getId(),
                "isBookingBlocked", false
        ));

        // 1. Anonymous without token -> 401 Unauthorized on POST and PUT
        mockMvc.perform(post("/api/v1/equipment-models")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(put("/api/v1/equipment-models/{id}", existingModel.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT, CURATOR, EVENT_CURATOR -> 403 Forbidden on POST and PUT
        for (String nonAdminToken : List.of(studentToken, curatorToken, eventCuratorToken)) {
            mockMvc.perform(post("/api/v1/equipment-models")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));

            mockMvc.perform(put("/api/v1/equipment-models/{id}", existingModel.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. ADMIN -> 201 Created and 200 OK
        MvcResult created = mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isCreated())
                .andReturn();
        long createdId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(put("/api/v1/equipment-models/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(createdId));
    }

    @Test
    void createMinimalAndFullAndUpdateModelShouldPersistJsonbSpecsTaskTypesSettingsAndBlockingInPostgres()
            throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        List<EquipmentCategoryEntity> categories = categoryRepository.findAllByOrderByIdAsc();
        assertThat(categories).hasSizeGreaterThanOrEqualTo(2);
        EquipmentCategoryEntity cat1 = categories.get(0);
        EquipmentCategoryEntity cat2 = categories.get(1);

        List<TaskTypeEntity> taskTypes = taskTypeRepository.findAllByOrderByIdAsc();
        assertThat(taskTypes).hasSizeGreaterThanOrEqualTo(3);
        TaskTypeEntity tt1 = taskTypes.get(0);
        TaskTypeEntity tt2 = taskTypes.get(1);
        TaskTypeEntity tt3 = taskTypes.get(2);

        // 1. Minimal POST: null specs -> {} in PostgreSQL, empty allowedTaskTypes, effective limits from booking_settings
        MvcResult minResult = mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "  Минимальная модель  ",
                                "categoryId", cat1.getId()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value("Минимальная модель"))
                .andExpect(jsonPath("$.brand").value(nullValue()))
                .andExpect(jsonPath("$.model").value(nullValue()))
                .andExpect(jsonPath("$.photoUrl").value(nullValue()))
                .andExpect(jsonPath("$.specs").isMap())
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value(nullValue()))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(14))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(0))
                .andExpect(jsonPath("$.allowedTaskTypes", hasSize(0)))
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_UTC_REGEX)))
                .andReturn();

        long minimalId = objectMapper.readTree(minResult.getResponse().getContentAsString()).get("id").asLong();
        entityManager.flush();
        entityManager.clear();

        // Reload empty JSONB '{}' from PostgreSQL directly via JPA and raw SQL
        EquipmentModelEntity reloadedMinimal = equipmentModelRepository.findWithDetailsById(minimalId).orElseThrow();
        assertThat(reloadedMinimal.getSpecs()).isEmpty();
        assertThat(reloadedMinimal.getAllowedTaskTypes()).isEmpty();
        String rawSpecsJson = jdbcTemplate.queryForObject(
                "SELECT specs::text FROM equipment_models WHERE id = ?",
                String.class,
                minimalId
        );
        assertThat(rawSpecsJson).isEqualTo("{}");

        // Update booking_settings and verify effective limits react dynamically when overrides are null
        mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"21\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/settings/default_min_advance_hours")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"12\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Модель без override",
                                "categoryId", cat1.getId()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(21))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(12));

        // 2. Full POST: nested JSONB specs, allowedTaskTypeIds (passed unsorted -> sorted ASC), and explicit overrides
        Map<String, Object> extraNested = new LinkedHashMap<>();
        extraNested.put("a", 1);
        extraNested.put("note", null);

        Map<String, Object> fullSpecs = new LinkedHashMap<>();
        fullSpecs.put("lumens", 3600);
        fullSpecs.put("ports", List.of("HDMI", "VGA"));
        fullSpecs.put("extra", extraNested);

        Map<String, Object> fullCreateBody = new LinkedHashMap<>();
        fullCreateBody.put("name", "  Проектор Epson EB-685W  ");
        fullCreateBody.put("brand", "  Epson  ");
        fullCreateBody.put("model", "  EB-685W  ");
        fullCreateBody.put("categoryId", cat1.getId());
        fullCreateBody.put("photoUrl", "  equipment/epson-eb-685w/main.jpg  ");
        fullCreateBody.put("specs", fullSpecs);
        fullCreateBody.put("maxBookingDaysOverride", 7);
        fullCreateBody.put("minAdvanceHoursOverride", 24);
        fullCreateBody.put("allowedTaskTypeIds", List.of(tt3.getId(), tt1.getId()));

        MvcResult fullResult = mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fullCreateBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Проектор Epson EB-685W"))
                .andExpect(jsonPath("$.brand").value("Epson"))
                .andExpect(jsonPath("$.model").value("EB-685W"))
                .andExpect(jsonPath("$.category.id").value(cat1.getId()))
                .andExpect(jsonPath("$.category.code").value(cat1.getCode()))
                .andExpect(jsonPath("$.photoUrl").value("equipment/epson-eb-685w/main.jpg"))
                .andExpect(jsonPath("$.specs.lumens").value(3600))
                .andExpect(jsonPath("$.specs.ports[0]").value("HDMI"))
                .andExpect(jsonPath("$.specs.ports[1]").value("VGA"))
                .andExpect(jsonPath("$.specs.extra.a").value(1))
                .andExpect(jsonPath("$.specs.extra.note").value(nullValue()))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.maxBookingDaysOverride").value(7))
                .andExpect(jsonPath("$.minAdvanceHoursOverride").value(24))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(7))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(24))
                .andExpect(jsonPath("$.allowedTaskTypes", hasSize(2)))
                .andExpect(jsonPath("$.allowedTaskTypes[0].id").value(tt1.getId()))
                .andExpect(jsonPath("$.allowedTaskTypes[1].id").value(tt3.getId()))
                .andReturn();

        JsonNode fullJson = objectMapper.readTree(fullResult.getResponse().getContentAsString());
        assertThat(fullJson.has("isBookingBlocked")).isTrue();
        assertThat(fullJson.has("bookingBlocked")).isFalse();
        long fullModelId = fullJson.get("id").asLong();

        // Force flush & clear persistence context, then verify real round-trip from PostgreSQL
        entityManager.flush();
        entityManager.clear();

        EquipmentModelEntity reloadedFull = equipmentModelRepository.findWithDetailsById(fullModelId).orElseThrow();
        Instant originalCreatedAt = reloadedFull.getCreatedAt();
        assertThat(reloadedFull.getName()).isEqualTo("Проектор Epson EB-685W");
        assertThat(reloadedFull.getCategory().getId()).isEqualTo(cat1.getId());
        assertThat(reloadedFull.getSpecs()).containsEntry("lumens", 3600);
        assertThat(reloadedFull.getSpecs().get("ports")).isEqualTo(List.of("HDMI", "VGA"));
        @SuppressWarnings("unchecked")
        Map<String, Object> reloadedExtra = (Map<String, Object>) reloadedFull.getSpecs().get("extra");
        assertThat(reloadedExtra).containsEntry("a", 1);
        assertThat(reloadedExtra).containsKey("note");
        assertThat(reloadedExtra.get("note")).isNull();
        assertThat(reloadedFull.getAllowedTaskTypes())
                .extracting(TaskTypeEntity::getId)
                .containsExactlyInAnyOrder(tt1.getId(), tt3.getId());

        // 3. PUT: update category, task types, https photoUrl, nested specs, and block with reason
        Map<String, Object> updateBlockedBody = new LinkedHashMap<>();
        updateBlockedBody.put("name", "  Обновлённая модель  ");
        updateBlockedBody.put("brand", "Epson Pro");
        updateBlockedBody.put("model", "EB-700U");
        updateBlockedBody.put("categoryId", cat2.getId());
        updateBlockedBody.put("photoUrl", "https://cdn.example.com/equipment/eb-700u.jpg");
        updateBlockedBody.put("specs", Map.of("lumens", 4000, "ports", List.of("HDMI")));
        updateBlockedBody.put("maxBookingDaysOverride", 5);
        updateBlockedBody.put("minAdvanceHoursOverride", 48);
        updateBlockedBody.put("allowedTaskTypeIds", List.of(tt2.getId()));
        updateBlockedBody.put("isBookingBlocked", true);
        updateBlockedBody.put("blockReason", "  Требуется замена лампы  ");

        mockMvc.perform(put("/api/v1/equipment-models/{id}", fullModelId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBlockedBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(fullModelId))
                .andExpect(jsonPath("$.name").value("Обновлённая модель"))
                .andExpect(jsonPath("$.category.id").value(cat2.getId()))
                .andExpect(jsonPath("$.photoUrl").value("https://cdn.example.com/equipment/eb-700u.jpg"))
                .andExpect(jsonPath("$.specs.lumens").value(4000))
                .andExpect(jsonPath("$.isBookingBlocked").value(true))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value("Требуется замена лампы"))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(5))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(48))
                .andExpect(jsonPath("$.allowedTaskTypes", hasSize(1)))
                .andExpect(jsonPath("$.allowedTaskTypes[0].id").value(tt2.getId()));

        entityManager.flush();
        entityManager.clear();

        EquipmentModelEntity reloadedBlocked = equipmentModelRepository.findWithDetailsById(fullModelId).orElseThrow();
        assertThat(reloadedBlocked.isBookingBlocked()).isTrue();
        assertThat(reloadedBlocked.getBlockReason()).isEqualTo("Требуется замена лампы");
        assertThat(reloadedBlocked.getCategory().getId()).isEqualTo(cat2.getId());
        assertThat(reloadedBlocked.getCreatedAt()).isEqualTo(originalCreatedAt);
        assertThat(reloadedBlocked.getAllowedTaskTypes())
                .extracting(TaskTypeEntity::getId)
                .containsExactly(tt2.getId());

        // 4. PUT: unblock clears blockReason to null, empty allowedTaskTypeIds clears join table, null specs -> {}
        Map<String, Object> unblockBody = new LinkedHashMap<>();
        unblockBody.put("name", "Обновлённая модель");
        unblockBody.put("categoryId", cat2.getId());
        unblockBody.put("allowedTaskTypeIds", List.of());
        unblockBody.put("isBookingBlocked", false);
        unblockBody.put("blockReason", "Устаревшая причина должна обнулиться");

        mockMvc.perform(put("/api/v1/equipment-models/{id}", fullModelId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unblockBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.blockReason").value(nullValue()))
                .andExpect(jsonPath("$.specs").isMap())
                .andExpect(jsonPath("$.allowedTaskTypes", hasSize(0)))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(21))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(12));

        entityManager.flush();
        entityManager.clear();

        EquipmentModelEntity reloadedUnblocked = equipmentModelRepository.findWithDetailsById(fullModelId).orElseThrow();
        assertThat(reloadedUnblocked.isBookingBlocked()).isFalse();
        assertThat(reloadedUnblocked.getBlockReason()).isNull();
        assertThat(reloadedUnblocked.getSpecs()).isEmpty();
        assertThat(reloadedUnblocked.getAllowedTaskTypes()).isEmpty();
    }

    @Test
    void shouldReturn400And404ForAllValidationAndNotFoundCases() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        TaskTypeEntity taskType = taskTypeRepository.findAllByOrderByIdAsc().getFirst();

        EquipmentModelEntity existing = new EquipmentModelEntity();
        existing.setName("Existing Model");
        existing.setCategory(category);
        existing = equipmentModelRepository.saveAndFlush(existing);
        long existingId = existing.getId();

        // 400: blank name
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "   ",
                                "categoryId", category.getId()
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.name").isNotEmpty());

        // 400: maxBookingDaysOverride = 0 and minAdvanceHoursOverride = -1
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invalid Limits",
                                "categoryId", category.getId(),
                                "maxBookingDaysOverride", 0,
                                "minAdvanceHoursOverride", -1
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.maxBookingDaysOverride").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.minAdvanceHoursOverride").isNotEmpty());

        // 400: unsafe photoUrl payloads
        for (String unsafeUrl : List.of(
                "javascript:alert(1)",
                "JaVaScRiPt:alert(1)",
                "data:text/html,<script>alert(1)</script>",
                "vbscript:msgbox(1)",
                "file:///etc/passwd",
                "//evil.com/x.jpg",
                "../secret.jpg",
                "equipment/<script>.jpg",
                "equipment/a.jpg\n",
                "https://user@evil.com/a.jpg"
        )) {
            mockMvc.perform(post("/api/v1/equipment-models")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "name", "Unsafe URL Model",
                                    "categoryId", category.getId(),
                                    "photoUrl", unsafeUrl
                            ))))
                    .andExpect(status().isBadRequest());
        }

        // 400: specs as JSON array []
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Array Specs\",\"categoryId\":" + category.getId() + ",\"specs\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 400: specs with blank key or excessive nesting depth (> 8)
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Blank Specs Key",
                                "categoryId", category.getId(),
                                "specs", Map.of("  ", 1)
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Null Byte Specs\",\"categoryId\":" + category.getId()
                                + ",\"specs\":{\"notes\":\"bad\\u0000value\"}}"))
                .andExpect(status().isBadRequest());

        Map<String, Object> deepSpecs = Map.of("leaf", "x");
        for (int i = 0; i < 8; i++) {
            deepSpecs = Map.of("n" + i, deepSpecs);
        }
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Too Deep Specs",
                                "categoryId", category.getId(),
                                "specs", deepSpecs
                        ))))
                .andExpect(status().isBadRequest());

        // 400: duplicate / non-positive allowedTaskTypeIds
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Dup Task Types",
                                "categoryId", category.getId(),
                                "allowedTaskTypeIds", List.of(taskType.getId(), taskType.getId())
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Zero Task Type",
                                "categoryId", category.getId(),
                                "allowedTaskTypeIds", List.of(0L)
                        ))))
                .andExpect(status().isBadRequest());

        // 400: PUT with isBookingBlocked=true and missing or whitespace blockReason
        mockMvc.perform(put("/api/v1/equipment-models/{id}", existingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Blocked Without Reason",
                                "categoryId", category.getId(),
                                "isBookingBlocked", true
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(put("/api/v1/equipment-models/{id}", existingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Blocked Blank Reason",
                                "categoryId", category.getId(),
                                "isBookingBlocked", true,
                                "blockReason", "   "
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 404: non-existent categoryId on POST
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Missing Category",
                                "categoryId", 9999999L
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // 404: non-existent taskTypeId on POST
        mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Missing Task Type",
                                "categoryId", category.getId(),
                                "allowedTaskTypeIds", List.of(taskType.getId(), 9999999L)
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // 404: non-existent model id on PUT
        mockMvc.perform(put("/api/v1/equipment-models/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Missing Model",
                                "categoryId", category.getId(),
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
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

    private Long insertTestEvent(Long createdByUserId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "EqModel Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                createdByUserId
        );
    }
}
