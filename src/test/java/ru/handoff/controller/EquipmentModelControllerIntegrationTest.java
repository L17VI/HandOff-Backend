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
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentRecommendationRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
    private EquipmentUnitRepository equipmentUnitRepository;

    @Autowired
    private StorageLocationRepository storageLocationRepository;

    @Autowired
    private EquipmentRecommendationRepository recommendationRepository;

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

    @Test
    void catalogSecurityMatrixShouldEnforce401And403ForIncludeBlocked() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        StorageLocationEntity location = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1", "Внутренняя заметка");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        EquipmentModelEntity openModel = persistCatalogModel(
                "Open Catalog Model " + tag, "Epson", "M1", category, false, null, Set.of());
        persistUnit(openModel, "INV-CAT-OPEN-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location, false);

        EquipmentModelEntity blockedModel = persistCatalogModel(
                "Blocked Catalog Model " + tag, "Epson", "M2", category, true, "Профилактика", Set.of());
        persistUnit(blockedModel, "INV-CAT-BLK-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location, false);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        // 1. Anonymous -> 401 on GET /equipment-models and GET /equipment-models/{id}
        mockMvc.perform(get("/api/v1/equipment-models"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/equipment-models/{id}", openModel.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT, CURATOR, EVENT_CURATOR -> 200 on default GET and GET /{id}, strictly 403 on includeBlocked=true
        for (String nonAdminToken : List.of(studentToken, curatorToken, eventCuratorToken)) {
            MvcResult listResult = mockMvc.perform(get("/api/v1/equipment-models")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken)
                            .param("search", tag))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(1)))
                    .andExpect(jsonPath("$[0].id").value(openModel.getId()))
                    .andReturn();
            assertThat(listResult.getResponse().getContentAsString()).doesNotContain("boxNumber");

            mockMvc.perform(get("/api/v1/equipment-models/{id}", blockedModel.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(blockedModel.getId()))
                    .andExpect(jsonPath("$.isBookingBlocked").value(true))
                    .andExpect(jsonPath("$.blockReason").value("Профилактика"))
                    .andExpect(jsonPath("$.bookable").value(false))
                    .andExpect(jsonPath("$.availableUnitsCount").value(0));

            mockMvc.perform(get("/api/v1/equipment-models")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken)
                            .param("includeBlocked", "true"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));

            mockMvc.perform(get("/api/v1/equipment-models")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken)
                            .param("includeBlocked", "true")
                            .param("categoryId", "0"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. ADMIN -> 200 on includeBlocked=true and sees blocked model
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("search", tag)
                        .param("includeBlocked", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(openModel.getId()))
                .andExpect(jsonPath("$[1].id").value(blockedModel.getId()))
                .andExpect(jsonPath("$[1].isBookingBlocked").value(true))
                .andExpect(jsonPath("$[1].bookable").value(false))
                .andExpect(jsonPath("$[1].availableUnitsCount").value(0));
    }

    @Test
    void catalogShouldFilterByCategoryTaskTypeEscapedSearchAndHideUnavailableModels() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        List<EquipmentCategoryEntity> categories = categoryRepository.findAllByOrderByIdAsc();
        EquipmentCategoryEntity cat1 = categories.get(0);
        EquipmentCategoryEntity cat2 = categories.get(1);

        List<TaskTypeEntity> taskTypes = taskTypeRepository.findAllByOrderByIdAsc();
        TaskTypeEntity exhibition = findTaskTypeByCode(taskTypes, "EXHIBITION");
        TaskTypeEntity defense = findTaskTypeByCode(taskTypes, "DEFENSE");
        TaskTypeEntity testTask = findTaskTypeByCode(taskTypes, "TEST");

        StorageLocationEntity loc = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1", null);

        String tag = UUID.randomUUID().toString().substring(0, 8);
        EquipmentModelEntity allTasksModel = persistCatalogModel(
                "Catalog_" + tag + "_100%_Special", "Epson", "EB-685W", cat1, false, null, Set.of());
        persistUnit(allTasksModel, "INV-FLT-1-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, loc, false);

        EquipmentModelEntity multiTaskModel = persistCatalogModel(
                "Catalog_" + tag + "_100X_Special", "BenQ", "W1070", cat1, false, null, Set.of(testTask, exhibition));
        persistUnit(multiTaskModel, "INV-FLT-2-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, loc, false);

        EquipmentModelEntity exhibitionOnlyCat2 = persistCatalogModel(
                "Catalog_" + tag + "_Cat2", "Apple", "Mac mini", cat2, false, null, Set.of(exhibition));
        persistUnit(exhibitionOnlyCat2, "INV-FLT-3-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, loc, false);

        EquipmentModelEntity blockedModel = persistCatalogModel(
                "Catalog_" + tag + "_Blocked", "Sony", "VPL", cat1, true, "Блокировка модели", Set.of());
        persistUnit(blockedModel, "INV-FLT-4-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, loc, false);

        EquipmentModelEntity defectiveOnlyModel = persistCatalogModel(
                "Catalog_" + tag + "_Defective", "Optoma", "HD", cat1, false, null, Set.of());
        persistUnit(defectiveOnlyModel, "INV-FLT-5-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.DEFECTIVE, loc, false);

        EquipmentModelEntity blockedUnitOnlyModel = persistCatalogModel(
                "Catalog_" + tag + "_UnitBlocked", "LG", "CineBeam", cat1, false, null, Set.of());
        persistUnit(blockedUnitOnlyModel, "INV-FLT-6-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, loc, true);

        EquipmentModelEntity zeroUnitsModel = persistCatalogModel(
                "Catalog_" + tag + "_ZeroUnits", "Acer", "X1", cat1, false, null, Set.of());

        entityManager.flush();
        entityManager.clear();

        // 1. Default catalog hides blocked model and models without any WORKING unblocked unit
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(allTasksModel.getId()))
                .andExpect(jsonPath("$[1].id").value(multiTaskModel.getId()))
                .andExpect(jsonPath("$[1].allowedTaskTypes", hasSize(2)))
                .andExpect(jsonPath("$[1].allowedTaskTypes[0].id").value(Math.min(exhibition.getId(), testTask.getId())))
                .andExpect(jsonPath("$[1].allowedTaskTypes[1].id").value(Math.max(exhibition.getId(), testTask.getId())))
                .andExpect(jsonPath("$[2].id").value(exhibitionOnlyCat2.getId()));

        // 2. ADMIN with includeBlocked=true sees all 7 models including 0-unit and defective-only
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("search", tag)
                        .param("includeBlocked", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[6].id").value(zeroUnitsModel.getId()))
                .andExpect(jsonPath("$[6].totalWorkingUnits").value(0))
                .andExpect(jsonPath("$[6].bookable").value(false));

        // 3. Filter by taskTypeId=DEFENSE -> only empty allowedTaskTypes model matches
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", tag)
                        .param("taskTypeId", defense.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(allTasksModel.getId()));

        // 4. Filter by taskTypeId=EXHIBITION -> all 3 open models match without duplicates
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", tag)
                        .param("taskTypeId", exhibition.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));

        // 5. Filter by categoryId
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", tag)
                        .param("categoryId", cat2.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(exhibitionOnlyCat2.getId()));

        // 6. Search by brand/model case-insensitively and verify % and _ are escaped (not wildcards)
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", "eb-685w"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + allTasksModel.getId() + ")]", hasSize(1)));

        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", tag + "_100%_special"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(allTasksModel.getId()));
    }

    @Test
    void catalogAndDetailShouldComputeAvailabilityExternalFlagsSectorsWithoutBoxNumberAndRecommendations()
            throws Exception {
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        List<EquipmentCategoryEntity> categories = categoryRepository.findAllByOrderByIdAsc();
        EquipmentCategoryEntity cat1 = categories.get(0);
        EquipmentCategoryEntity cat2 = categories.get(1);

        StorageLocationEntity audLoc = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка-Секрет-1", "Секретная заметка");
        StorageLocationEntity homeLoc = persistLocation(
                StorageLocationType.ADMIN_HOME, null, "Дом администратора", null, "Коробка-Секрет-2", "Домашняя заметка");
        StorageLocationEntity extLoc = persistLocation(
                StorageLocationType.EXTERNAL_VENUE, null, "Артэтаж", "Склад площадки", "Внешний-Ящик-77", "Внешняя заметка");
        StorageLocationEntity defectiveLoc = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус B", "B101", "Стеллаж Z", "Коробка-Дефектная", null);

        String tag = UUID.randomUUID().toString().substring(0, 8);
        EquipmentModelEntity mainModel = persistCatalogModel(
                "Avail_" + tag + "_Main", "Epson", "EB-X41", cat1, false, null, Set.of());
        EquipmentModelEntity externalOnlyModel = persistCatalogModel(
                "Avail_" + tag + "_External", "Custom", "CUBE-1", cat2, false, null, Set.of());
        EquipmentModelEntity externalVenueModel = persistCatalogModel(
                "Avail_" + tag + "_ExtVenue", "Custom", "STAND-2", cat2, false, null, Set.of());
        EquipmentModelEntity mixedModel = persistCatalogModel(
                "Avail_" + tag + "_Mixed", "Custom", "MIX-3", cat2, false, null, Set.of());
        EquipmentModelEntity recByModelTarget = persistCatalogModel(
                "Avail_" + tag + "_RecModelTarget", "UGREEN", "HD-5", cat2, false, null, Set.of());
        EquipmentModelEntity recByCatTarget = persistCatalogModel(
                "Avail_" + tag + "_RecCatTarget", "Belkin", "PWR-1", cat2, false, null, Set.of());

        EquipmentUnitEntity uApproved = persistUnit(
                mainModel, "INV-AV-1-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity uIssued = persistUnit(
                mainModel, "INV-AV-2-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity uOverdue = persistUnit(
                mainModel, "INV-AV-3-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity uPending = persistUnit(
                mainModel, "INV-AV-4-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity uCancelled = persistUnit(
                mainModel, "INV-AV-5-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, homeLoc, false);
        EquipmentUnitEntity uReturned = persistUnit(
                mainModel, "INV-AV-6-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity uAdjBefore = persistUnit(
                mainModel, "INV-AV-7-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        EquipmentUnitEntity uAdjAfter = persistUnit(
                mainModel, "INV-AV-8-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        persistUnit(mainModel, "INV-AV-DEF-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.DEFECTIVE, defectiveLoc, false);

        persistUnit(externalOnlyModel, "INV-EXT-1-" + tag, OwnerInfo.EXTERNAL, ConditionStatus.WORKING, extLoc, false);
        persistUnit(externalVenueModel, "INV-EXT-2-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, extLoc, false);
        persistUnit(mixedModel, "INV-MIX-1-" + tag, OwnerInfo.EXTERNAL, ConditionStatus.WORKING, extLoc, false);
        persistUnit(mixedModel, "INV-MIX-2-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        persistUnit(recByModelTarget, "INV-REC-1-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);
        persistUnit(recByCatTarget, "INV-REC-2-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc, false);

        Instant queryStart = Instant.parse("2026-12-25T09:00:00Z");
        Instant queryEnd = Instant.parse("2026-12-25T18:00:00Z");

        insertUnitReservation(student.getId(), mainModel.getId(), uApproved.getId(),
                "APPROVED", Instant.parse("2026-12-25T08:00:00Z"), Instant.parse("2026-12-25T12:00:00Z"));
        insertUnitReservation(student.getId(), mainModel.getId(), uIssued.getId(),
                "ISSUED", Instant.parse("2026-12-25T17:00:00Z"), Instant.parse("2026-12-26T10:00:00Z"));
        insertUnitReservation(student.getId(), mainModel.getId(), uOverdue.getId(),
                "OVERDUE", Instant.parse("2026-12-24T09:00:00Z"), Instant.parse("2026-12-25T09:01:00Z"));
        insertUnitReservation(student.getId(), mainModel.getId(), uPending.getId(),
                "PENDING", queryStart, queryEnd);
        insertUnitReservation(student.getId(), mainModel.getId(), uCancelled.getId(),
                "CANCELLED", queryStart, queryEnd);
        insertUnitReservation(student.getId(), mainModel.getId(), uReturned.getId(),
                "RETURNED", queryStart, queryEnd);
        insertUnitReservation(student.getId(), mainModel.getId(), uAdjBefore.getId(),
                "APPROVED", Instant.parse("2026-12-24T09:00:00Z"), queryStart);
        insertUnitReservation(student.getId(), mainModel.getId(), uAdjAfter.getId(),
                "APPROVED", queryEnd, Instant.parse("2026-12-26T18:00:00Z"));

        EquipmentRecommendationEntity catRec = new EquipmentRecommendationEntity();
        catRec.setSourceCategory(cat1);
        catRec.setRecommendedModel(recByCatTarget);
        catRec.setRecommendedQuantity(1);
        catRec.setMandatoryHint(true);
        catRec.setNote("Рекомендация по категории");
        catRec = recommendationRepository.saveAndFlush(catRec);

        EquipmentRecommendationEntity modelRec = new EquipmentRecommendationEntity();
        modelRec.setSourceModel(mainModel);
        modelRec.setRecommendedModel(recByModelTarget);
        modelRec.setRecommendedQuantity(2);
        modelRec.setMandatoryHint(false);
        modelRec.setNote("Рекомендация по модели");
        modelRec = recommendationRepository.saveAndFlush(modelRec);

        entityManager.flush();
        entityManager.clear();

        // 1. Without dates: availableUnitsCount == totalWorkingUnits == 8
        mockMvc.perform(get("/api/v1/equipment-models/{id}", mainModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalWorkingUnits").value(8))
                .andExpect(jsonPath("$.availableUnitsCount").value(8));

        // 2. With YYYY-MM-DD window -> expands to 09:00:00Z..18:00:00Z, subtracts APPROVED/ISSUED/OVERDUE (8 - 3 = 5)
        MvcResult listResult = mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", tag)
                        .param("startDate", "2026-12-25")
                        .param("endDate", "2026-12-25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andReturn();

        String rawListBody = listResult.getResponse().getContentAsString();
        assertThat(rawListBody).doesNotContain(
                "boxNumber",
                "Коробка-Секрет",
                "Коробка-Дефектная",
                "Внешний-Ящик-77",
                "Секретная заметка",
                "Домашняя заметка",
                "Внешняя заметка",
                "Корпус B"
        );

        JsonNode listJson = objectMapper.readTree(rawListBody);
        JsonNode mainNode = findById(listJson, mainModel.getId());
        assertThat(mainNode.get("bookable").asBoolean()).isTrue();
        assertThat(mainNode.get("availabilityNote").isNull()).isTrue();
        assertThat(mainNode.get("totalWorkingUnits").asInt()).isEqualTo(8);
        assertThat(mainNode.get("availableUnitsCount").asInt()).isEqualTo(5);
        assertThat(mainNode.get("storageSectors").get(0).asString()).isEqualTo("Дом администратора");
        assertThat(mainNode.get("storageSectors").get(1).asString()).isEqualTo("Корпус D, ауд. D734, Стеллаж A");
        assertThat(mainNode.get("storageSectors")).hasSize(2);

        JsonNode extOnlyNode = findById(listJson, externalOnlyModel.getId());
        assertThat(extOnlyNode.get("bookable").asBoolean()).isFalse();
        assertThat(extOnlyNode.get("availabilityNote").asString()).isEqualTo("Уточнить доступность");
        assertThat(extOnlyNode.get("storageSectors").get(0).asString()).isEqualTo("Артэтаж, Склад площадки");

        JsonNode extVenueNode = findById(listJson, externalVenueModel.getId());
        assertThat(extVenueNode.get("bookable").asBoolean()).isFalse();
        assertThat(extVenueNode.get("availabilityNote").asString()).isEqualTo("Уточнить доступность");

        JsonNode mixedNode = findById(listJson, mixedModel.getId());
        assertThat(mixedNode.get("bookable").asBoolean()).isTrue();
        assertThat(mixedNode.get("availabilityNote").isNull()).isTrue();
        assertThat(mixedNode.get("totalWorkingUnits").asInt()).isEqualTo(2);

        // 3. Detail endpoint combines MODEL + CATEGORY recommendations and serializes isMandatoryHint properly
        MvcResult detailResult = mockMvc.perform(get("/api/v1/equipment-models/{id}", mainModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("startDate", "2026-12-25T09:00:00Z")
                        .param("endDate", "2026-12-25T18:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalWorkingUnits").value(8))
                .andExpect(jsonPath("$.availableUnitsCount").value(5))
                .andExpect(jsonPath("$.recommendations[?(@.id == " + modelRec.getId() + ")].sourceType").value("MODEL"))
                .andExpect(jsonPath("$.recommendations[?(@.id == " + modelRec.getId() + ")].isMandatoryHint").value(false))
                .andExpect(jsonPath("$.recommendations[?(@.id == " + catRec.getId() + ")].sourceType").value("CATEGORY"))
                .andExpect(jsonPath("$.recommendations[?(@.id == " + catRec.getId() + ")].isMandatoryHint").value(true))
                .andReturn();

        String rawDetailBody = detailResult.getResponse().getContentAsString();
        assertThat(rawDetailBody).doesNotContain("boxNumber", "Коробка-Секрет", "mandatoryHint");
        JsonNode recs = objectMapper.readTree(rawDetailBody).get("recommendations");
        assertThat(recs.get(0).get("id").asLong()).isEqualTo(modelRec.getId());
        assertThat(recs.get(0).has("isMandatoryHint")).isTrue();
        assertThat(recs.get(0).has("mandatoryHint")).isFalse();
    }

    @Test
    void catalogAndDetailShouldReturn400And404ForInvalidParams() throws Exception {
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistCatalogModel(
                "Validation Model " + UUID.randomUUID(), null, null, category, false, null, Set.of());

        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("startDate", "2026-12-20"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("endDate", "2026-12-20"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("startDate", "2026-12-20T18:00:00Z")
                        .param("endDate", "2026-12-20T18:00:00Z"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("startDate", "2026-12-21")
                        .param("endDate", "2026-12-20"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("categoryId", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("taskTypeId", "-1"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/equipment-models/{id}", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("startDate", "2026-12-20"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models/{id}", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("startDate", "2026-12-21")
                        .param("endDate", "2026-12-20"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/equipment-models/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    private EquipmentModelEntity persistCatalogModel(
            String name,
            String brand,
            String modelCode,
            EquipmentCategoryEntity category,
            boolean bookingBlocked,
            String blockReason,
            Set<TaskTypeEntity> allowedTaskTypes
    ) {
        EquipmentModelEntity entity = new EquipmentModelEntity();
        entity.setName(name);
        entity.setBrand(brand);
        entity.setModel(modelCode);
        entity.setCategory(category);
        entity.setBookingBlocked(bookingBlocked);
        entity.setBlockReason(blockReason);
        entity.getAllowedTaskTypes().addAll(allowedTaskTypes);
        return equipmentModelRepository.saveAndFlush(entity);
    }

    private StorageLocationEntity persistLocation(
            StorageLocationType type,
            String building,
            String room,
            String sector,
            String boxNumber,
            String notes
    ) {
        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(type);
        location.setBuilding(building);
        location.setRoom(room);
        location.setSector(sector);
        location.setBoxNumber(boxNumber);
        location.setNotes(notes);
        return storageLocationRepository.saveAndFlush(location);
    }

    private EquipmentUnitEntity persistUnit(
            EquipmentModelEntity model,
            String inventoryNumber,
            OwnerInfo ownerInfo,
            ConditionStatus conditionStatus,
            StorageLocationEntity storageLocation,
            boolean bookingBlocked
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber(inventoryNumber);
        unit.setOwnerInfo(ownerInfo);
        unit.setRequiresUniversityPass(false);
        unit.setConditionStatus(conditionStatus);
        unit.setStorageLocation(storageLocation);
        unit.setBookingBlocked(bookingBlocked);
        unit.setBlockReason(bookingBlocked ? "Blocked unit for test" : null);
        return equipmentUnitRepository.saveAndFlush(unit);
    }

    private void insertUnitReservation(
            Long userId,
            Long modelId,
            Long unitId,
            String status,
            Instant startDate,
            Instant endDate
    ) {
        Long requestId = jdbcTemplate.queryForObject(
                """
                INSERT INTO requests (
                    user_id, usage_location, usage_location_type, start_date, end_date, status, purpose
                )
                VALUES (?, ?, 'UNIVERSITY_BUILDING', ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                userId,
                "Аудитория D401",
                Timestamp.from(startDate),
                Timestamp.from(endDate),
                status,
                "Тест каталога " + status + " " + UUID.randomUUID()
        );
        Long requestItemId = jdbcTemplate.queryForObject(
                """
                INSERT INTO request_items (request_id, model_id, quantity)
                VALUES (?, ?, 1)
                RETURNING id
                """,
                Long.class,
                requestId,
                modelId
        );
        jdbcTemplate.update(
                "INSERT INTO request_item_units (request_item_id, unit_id) VALUES (?, ?)",
                requestItemId,
                unitId
        );
    }

    @Test
    void modelDetailAndListShouldExposeNullableOverridesAlongsideEffectiveSettings() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        StorageLocationEntity location = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1", null);

        // Create model without overrides
        MvcResult noOverrideResult = mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "No Override Model " + UUID.randomUUID().toString().substring(0, 6),
                                "categoryId", category.getId()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long noOverrideId = objectMapper.readTree(noOverrideResult.getResponse().getContentAsString()).get("id").asLong();

        // Create model with explicit overrides
        MvcResult withOverrideResult = mockMvc.perform(post("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "With Override Model " + UUID.randomUUID().toString().substring(0, 6),
                                "categoryId", category.getId(),
                                "maxBookingDaysOverride", 5,
                                "minAdvanceHoursOverride", 48
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long withOverrideId = objectMapper.readTree(withOverrideResult.getResponse().getContentAsString()).get("id").asLong();

        persistUnit(
                equipmentModelRepository.findById(noOverrideId).orElseThrow(),
                "OVR-NO-" + UUID.randomUUID().toString().substring(0, 8),
                OwnerInfo.UNIVERSITY,
                ConditionStatus.WORKING,
                location,
                false
        );
        persistUnit(
                equipmentModelRepository.findById(withOverrideId).orElseThrow(),
                "OVR-YES-" + UUID.randomUUID().toString().substring(0, 8),
                OwnerInfo.UNIVERSITY,
                ConditionStatus.WORKING,
                location,
                false
        );

        int globalMaxDays = Integer.parseInt(jdbcTemplate.queryForObject(
                "SELECT setting_value FROM booking_settings WHERE setting_key = 'default_max_booking_days'",
                String.class));
        int globalMinHours = Integer.parseInt(jdbcTemplate.queryForObject(
                "SELECT setting_value FROM booking_settings WHERE setting_key = 'default_min_advance_hours'",
                String.class));

        entityManager.flush();
        entityManager.clear();

        // Verify GET /api/v1/equipment-models/{id} without overrides
        mockMvc.perform(get("/api/v1/equipment-models/{id}", noOverrideId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxBookingDaysOverride").value(nullValue()))
                .andExpect(jsonPath("$.minAdvanceHoursOverride").value(nullValue()))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(globalMaxDays))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(globalMinHours));

        // Verify GET /api/v1/equipment-models/{id} with overrides
        mockMvc.perform(get("/api/v1/equipment-models/{id}", withOverrideId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxBookingDaysOverride").value(5))
                .andExpect(jsonPath("$.minAdvanceHoursOverride").value(48))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(5))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(48));

        // Verify GET /api/v1/equipment-models list contains both with expected override fields
        MvcResult listResult = mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode listJson = objectMapper.readTree(listResult.getResponse().getContentAsString());

        JsonNode noOverrideNode = findById(listJson, noOverrideId);
        assertThat(noOverrideNode.get("maxBookingDaysOverride").isNull()).isTrue();
        assertThat(noOverrideNode.get("minAdvanceHoursOverride").isNull()).isTrue();
        assertThat(noOverrideNode.get("effectiveMaxBookingDays").asInt()).isEqualTo(globalMaxDays);
        assertThat(noOverrideNode.get("effectiveMinAdvanceHours").asInt()).isEqualTo(globalMinHours);

        JsonNode withOverrideNode = findById(listJson, withOverrideId);
        assertThat(withOverrideNode.get("maxBookingDaysOverride").asInt()).isEqualTo(5);
        assertThat(withOverrideNode.get("minAdvanceHoursOverride").asInt()).isEqualTo(48);
        assertThat(withOverrideNode.get("effectiveMaxBookingDays").asInt()).isEqualTo(5);
        assertThat(withOverrideNode.get("effectiveMinAdvanceHours").asInt()).isEqualTo(48);

        // Update overrides via PUT and verify updated values are returned
        mockMvc.perform(put("/api/v1/equipment-models/{id}", noOverrideId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Updated Override Model",
                                "categoryId", category.getId(),
                                "maxBookingDaysOverride", 3,
                                "minAdvanceHoursOverride", 0,
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isOk());

        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/api/v1/equipment-models/{id}", noOverrideId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxBookingDaysOverride").value(3))
                .andExpect(jsonPath("$.minAdvanceHoursOverride").value(0))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(3))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(0));
    }

    private static TaskTypeEntity findTaskTypeByCode(List<TaskTypeEntity> taskTypes, String code) {
        return taskTypes.stream()
                .filter(t -> code.equals(t.getCode()))
                .findFirst()
                .orElseThrow();
    }

    private static JsonNode findById(JsonNode arrayNode, Long id) {
        for (JsonNode node : arrayNode) {
            if (node.get("id").asLong() == id) {
                return node;
            }
        }
        throw new AssertionError("Model id " + id + " was not found in response array");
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
