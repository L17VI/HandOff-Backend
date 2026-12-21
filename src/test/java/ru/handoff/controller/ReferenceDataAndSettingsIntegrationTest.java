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
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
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
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
class ReferenceDataAndSettingsIntegrationTest {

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
    private StorageLocationRepository storageLocationRepository;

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
    void securityMatrixShouldEnforce401AndRolePermissionsOnAllEightEndpoints() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        StorageLocationEntity existingLocation = new StorageLocationEntity();
        existingLocation.setLocationType(StorageLocationType.AUDITORIUM);
        existingLocation.setBuilding("Корпус D");
        existingLocation.setRoom("D401");
        existingLocation = storageLocationRepository.saveAndFlush(existingLocation);
        long locationId = existingLocation.getId();

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String newCategoryJson = objectMapper.writeValueAsString(Map.of(
                "code", "SEC_CAT_" + UUID.randomUUID().toString().substring(0, 8),
                "name", "Security Test Category " + UUID.randomUUID()
        ));
        String locationJson = objectMapper.writeValueAsString(Map.of(
                "locationType", "AUDITORIUM",
                "building", "Корпус S",
                "room", "S101"
        ));
        String updateLocationJson = objectMapper.writeValueAsString(Map.of(
                "locationType", "AUDITORIUM",
                "building", "Корпус D",
                "room", "D402"
        ));
        String patchSettingJson = objectMapper.writeValueAsString(Map.of("settingValue", "30"));

        // 1. Unauthenticated -> 401 on all 8 endpoints
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON).content(newCategoryJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/task-types"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/storage-locations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/storage-locations").contentType(MediaType.APPLICATION_JSON).content(locationJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(put("/api/v1/storage-locations/{id}", locationId)
                        .contentType(MediaType.APPLICATION_JSON).content(updateLocationJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/settings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                        .contentType(MediaType.APPLICATION_JSON).content(patchSettingJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT & EVENT_CURATOR: 200 on /categories & /task-types, 403 on all other endpoints
        for (String restrictedRoleToken : List.of(studentToken, eventCuratorToken)) {
            mockMvc.perform(get("/api/v1/categories")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/task-types")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/categories")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(newCategoryJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(get("/api/v1/storage-locations")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(post("/api/v1/storage-locations")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(locationJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(put("/api/v1/storage-locations/{id}", locationId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateLocationJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(get("/api/v1/settings")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
            mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedRoleToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(patchSettingJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. CURATOR: 200 on all 4 GET endpoints, 403 on all 4 write endpoints
        mockMvc.perform(get("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(newCategoryJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(locationJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/storage-locations/{id}", locationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateLocationJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchSettingJson))
                .andExpect(status().isForbidden());

        // 4. ADMIN: full access to all 8 endpoints
        mockMvc.perform(get("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(newCategoryJson))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(locationJson))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/storage-locations/{id}", locationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateLocationJson))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchSettingJson))
                .andExpect(status().isOk());
    }

    @Test
    void categoriesAndTaskTypesShouldReturnSortedListsNormalizeAndRejectInvalidOrDuplicateEntries() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        MvcResult categoriesResult = mockMvc.perform(get("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(4))))
                .andReturn();

        JsonNode categoriesJson = objectMapper.readTree(categoriesResult.getResponse().getContentAsString());
        assertSortedByLongField(categoriesJson, "id");
        assertThat(extractStrings(categoriesJson, "code"))
                .containsSubsequence("PROJECTOR", "CABLE", "FURNITURE", "COMPUTER");

        MvcResult taskTypesResult = mockMvc.perform(get("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(3))))
                .andReturn();

        JsonNode taskTypesJson = objectMapper.readTree(taskTypesResult.getResponse().getContentAsString());
        assertSortedByLongField(taskTypesJson, "id");
        assertThat(extractStrings(taskTypesJson, "code"))
                .containsExactly("EXHIBITION", "DEFENSE", "TEST");

        // Create normalized category (whitespace description -> null)
        Map<String, Object> createBody = new LinkedHashMap<>();
        createBody.put("code", "  audio_lab  ");
        createBody.put("name", "  Аудиотехника  ");
        createBody.put("description", "   ");

        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.code").value("AUDIO_LAB"))
                .andExpect(jsonPath("$.name").value("Аудиотехника"))
                .andExpect(jsonPath("$.description").value(nullValue()));

        // Validation errors -> 400
        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"   \",\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.code").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.name").isNotEmpty());

        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "C".repeat(51),
                                "name", "N".repeat(101)
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.code").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.name").isNotEmpty());

        // Case-insensitive duplicates -> 409 Conflict
        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "audio_lab",
                                "name", "Уникальное название"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "UNIQUE_CODE",
                                "name", "аудиотехника"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void categoriesUpdateAndDeleteShouldEnforceSecurityValidationConflictsAndModelReferenceCheck() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        long catAId = createCategory(adminToken, "cat_upd_a", "Категория Обн A", "Исходное описание");
        long catBId = createCategory(adminToken, "cat_upd_b", "Категория Обн B", null);
        long usedCatId = createCategory(adminToken, "cat_used_del", "Категория Занята", null);
        insertTestEquipmentModel("Model Using Cat", usedCatId);

        String updatePayload = objectMapper.writeValueAsString(Map.of(
                "code", "cat_upd_a_v2",
                "name", "Категория Обн A v2",
                "description", "Обновлённое описание"
        ));

        // 401 without token
        mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/categories/{id}", catAId))
                .andExpect(status().isUnauthorized());

        // 403 for STUDENT, CURATOR, EVENT_CURATOR
        for (String token : List.of(studentToken, curatorToken, eventCuratorToken)) {
            mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updatePayload))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/v1/categories/{id}", catAId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isForbidden());
        }

        // PUT success -> 200
        mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(catAId))
                .andExpect(jsonPath("$.code").value("CAT_UPD_A_V2"))
                .andExpect(jsonPath("$.name").value("Категория Обн A v2"))
                .andExpect(jsonPath("$.description").value("Обновлённое описание"));

        // PUT keeping own code/name -> 200
        mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "cat_upd_a_v2",
                                "name", "Категория Обн A v2",
                                "description", "   "
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("CAT_UPD_A_V2"))
                .andExpect(jsonPath("$.description").value(nullValue()));

        // PUT conflict with another category's code/name -> 409
        mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "cat_upd_b",
                                "name", "Уникальное имя для A"
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "unique_code_a",
                                "name", "категория обн b"
                        ))))
                .andExpect(status().isConflict());

        // PUT invalid payload (including description > 2000) -> 400
        mockMvc.perform(put("/api/v1/categories/{id}", catAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", " ",
                                "name", "",
                                "description", "D".repeat(2001)
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.code").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.name").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.description").isNotEmpty());

        // PUT/DELETE non-existent -> 404
        mockMvc.perform(put("/api/v1/categories/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/categories/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // DELETE category referenced by equipment model -> 409
        mockMvc.perform(delete("/api/v1/categories/{id}", usedCatId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // DELETE unused category -> 204 and absent from GET
        mockMvc.perform(delete("/api/v1/categories/{id}", catBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        MvcResult listAfterDelete = mockMvc.perform(get("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode catsJson = objectMapper.readTree(listAfterDelete.getResponse().getContentAsString());
        assertThat(extractLongs(catsJson, "id")).doesNotContain(catBId);
    }

    @Test
    void taskTypesCrudShouldEnforceSecurityValidationConflictsAndReferenceChecks() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String createPayload = objectMapper.writeValueAsString(Map.of(
                "code", "  workshop_test ",
                "name", "  Воркшоп тест  ",
                "description", "  Описание  "
        ));
        String updatePayload = objectMapper.writeValueAsString(Map.of(
                "code", "workshop_upd",
                "name", "Воркшоп обновлённый",
                "description", "Новое описание"
        ));

        // 401 without token
        mockMvc.perform(post("/api/v1/task-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/task-types/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/task-types/{id}", 1L))
                .andExpect(status().isUnauthorized());

        // 403 for STUDENT, CURATOR, EVENT_CURATOR
        for (String token : List.of(studentToken, curatorToken, eventCuratorToken)) {
            mockMvc.perform(post("/api/v1/task-types")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createPayload))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/task-types/{id}", 1L)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updatePayload))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/v1/task-types/{id}", 1L)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isForbidden());
        }

        // POST success -> 201 with uppercased code
        MvcResult createdResult = mockMvc.perform(post("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("WORKSHOP_TEST"))
                .andExpect(jsonPath("$.name").value("Воркшоп тест"))
                .andExpect(jsonPath("$.description").value("Описание"))
                .andReturn();
        long ttAId = objectMapper.readTree(createdResult.getResponse().getContentAsString()).get("id").asLong();
        long ttBId = createTaskType(adminToken, "tt_second", "Второй тип", null);

        // POST duplicate code/name -> 409
        mockMvc.perform(post("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "workshop_test",
                                "name", "Уникальный"
                        ))))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "unique_tt",
                                "name", "воркшоп тест"
                        ))))
                .andExpect(status().isConflict());

        // POST invalid body -> 400
        mockMvc.perform(post("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", " ",
                                "name", "N".repeat(101),
                                "description", "D".repeat(2001)
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.code").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.name").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.description").isNotEmpty());

        // PUT success -> 200
        mockMvc.perform(put("/api/v1/task-types/{id}", ttAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ttAId))
                .andExpect(jsonPath("$.code").value("WORKSHOP_UPD"))
                .andExpect(jsonPath("$.name").value("Воркшоп обновлённый"))
                .andExpect(jsonPath("$.description").value("Новое описание"));

        // PUT keeping own code/name -> 200
        mockMvc.perform(put("/api/v1/task-types/{id}", ttAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "workshop_upd",
                                "name", "Воркшоп обновлённый",
                                "description", "   "
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(nullValue()));

        // PUT conflict with another task type -> 409
        mockMvc.perform(put("/api/v1/task-types/{id}", ttAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "tt_second",
                                "name", "Новое имя"
                        ))))
                .andExpect(status().isConflict());

        // PUT/DELETE non-existent -> 404
        mockMvc.perform(put("/api/v1/task-types/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/task-types/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // DELETE free task type -> 204
        mockMvc.perform(delete("/api/v1/task-types/{id}", ttBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        // DELETE task type used in equipment_model_allowed_task_types -> 409
        long catId = createCategory(adminToken, "tt_ref_cat", "Категория для TT", null);
        long modelId = insertTestEquipmentModel("Model With TT", catId);
        long ttUsedByModelId = createTaskType(adminToken, "tt_used_model", "Занят моделью", null);
        jdbcTemplate.update(
                "INSERT INTO equipment_model_allowed_task_types (model_id, task_type_id) VALUES (?, ?)",
                modelId,
                ttUsedByModelId
        );
        mockMvc.perform(delete("/api/v1/task-types/{id}", ttUsedByModelId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // DELETE task type used in requests -> 409
        long ttUsedByRequestId = createTaskType(adminToken, "tt_used_req", "Занят заявкой", null);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        jdbcTemplate.update(
                """
                INSERT INTO requests (user_id, task_type_id, usage_location, usage_location_type, start_date, end_date, status, purpose)
                VALUES (?, ?, 'Ауд. D401', 'UNIVERSITY_BUILDING', ?, ?, 'PENDING', 'Тест удаления типа задачи')
                """,
                student.getId(),
                ttUsedByRequestId,
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(3, ChronoUnit.DAYS))
        );
        mockMvc.perform(delete("/api/v1/task-types/{id}", ttUsedByRequestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    void storageLocationsShouldSupportCrudFilteringLikeEscapingValidationAnd404() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        long loc1Id = createStorageLocation(adminToken, Map.of(
                "locationType", "AUDITORIUM",
                "building", "  Корпус D ",
                "room", " D401 ",
                "sector", " Сектор B ",
                "boxNumber", " Коробка 4 ",
                "notes", "   "
        ));

        Map<String, Object> adminHomeReq = new LinkedHashMap<>();
        adminHomeReq.put("locationType", "ADMIN_HOME");
        adminHomeReq.put("building", "   ");
        adminHomeReq.put("room", "Дом администратора");
        adminHomeReq.put("sector", "");
        adminHomeReq.put("boxNumber", null);
        adminHomeReq.put("notes", "Личная техника");
        long loc2Id = createStorageLocation(adminToken, adminHomeReq);

        long loc3Id = createStorageLocation(adminToken, Map.of(
                "locationType", "EXTERNAL_VENUE",
                "building", "Корпус 100%",
                "room", "Room_A"
        ));

        long loc4Id = createStorageLocation(adminToken, Map.of(
                "locationType", "AUDITORIUM",
                "building", "O'Brien Hall",
                "room", "Lab'1"
        ));

        // Verify normalized null fields on loc1 & loc2
        MvcResult filteredResult = mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("locationType", "AUDITORIUM")
                        .param("building", "корпус d")
                        .param("room", "d40"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(loc1Id))
                .andExpect(jsonPath("$[0].building").value("Корпус D"))
                .andExpect(jsonPath("$[0].room").value("D401"))
                .andExpect(jsonPath("$[0].sector").value("Сектор B"))
                .andExpect(jsonPath("$[0].boxNumber").value("Коробка 4"))
                .andExpect(jsonPath("$[0].notes").value(nullValue()))
                .andReturn();

        assertSortedByLongField(objectMapper.readTree(filteredResult.getResponse().getContentAsString()), "id");

        // Wildcard '%' must match ONLY literal '%', not all rows
        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("building", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(loc3Id));

        // Wildcard '_' must match ONLY literal '_', not arbitrary single characters
        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("room", "_"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(loc3Id));

        // Single quote and SQL injection payload must be handled safely as literal parameter
        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("room", "'"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(loc4Id));

        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("room", "'; DROP TABLE storage_locations; --"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Invalid enum query parameter -> 400
        mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("locationType", "INVALID_TYPE"))
                .andExpect(status().isBadRequest());

        // Validation errors on POST -> 400
        mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationType\":\"AUDITORIUM\",\"room\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.room").isNotEmpty());

        mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"room\":\"D401\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.locationType").isNotEmpty());

        mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationType\":\"GARAGE\",\"room\":\"D401\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "locationType", "AUDITORIUM",
                                "building", "B".repeat(151),
                                "room", "R".repeat(101),
                                "sector", "S".repeat(101),
                                "boxNumber", "N".repeat(101)
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.building").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.room").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.sector").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.boxNumber").isNotEmpty());

        // PUT update & clearing optional fields -> 200
        mockMvc.perform(put("/api/v1/storage-locations/{id}", loc2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "locationType", "AUDITORIUM",
                                "building", "Корпус S",
                                "room", "S202",
                                "sector", "   ",
                                "notes", "Обновлено"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(loc2Id))
                .andExpect(jsonPath("$.locationType").value("AUDITORIUM"))
                .andExpect(jsonPath("$.building").value("Корпус S"))
                .andExpect(jsonPath("$.room").value("S202"))
                .andExpect(jsonPath("$.sector").value(nullValue()))
                .andExpect(jsonPath("$.boxNumber").value(nullValue()))
                .andExpect(jsonPath("$.notes").value("Обновлено"));

        // PUT non-existent id -> 404
        mockMvc.perform(put("/api/v1/storage-locations/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "locationType", "AUDITORIUM",
                                "room", "D401"
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void settingsShouldReturnSortedListValidateByTypeAndRecordAdminAuditFields() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        MvcResult listResult = mockMvc.perform(get("/api/v1/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andReturn();

        JsonNode settingsJson = objectMapper.readTree(listResult.getResponse().getContentAsString());
        List<String> keys = extractStrings(settingsJson, "settingKey");
        assertThat(keys).isSorted();
        assertThat(keys).containsExactly(
                "admin_home_min_advance_hours",
                "allow_student_extensions",
                "default_max_booking_days",
                "default_min_advance_hours",
                "task_type_priority_order",
                "university_pass_max_days"
        );
        for (JsonNode node : settingsJson) {
            assertThat(node.get("updatedAt").asString()).matches(ISO_UTC_REGEX);
        }

        // INT (*_days >= 1), ignores any spoofed updatedByUserId in body
        mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\" 21 \",\"updatedByUserId\":999999}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settingKey").value("default_max_booking_days"))
                .andExpect(jsonPath("$.settingValue").value("21"))
                .andExpect(jsonPath("$.valueType").value("INT"))
                .andExpect(jsonPath("$.updatedByUserId").value(admin.getId()))
                .andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_REGEX)));

        // INT (non-*_days allows 0)
        mockMvc.perform(patch("/api/v1/settings/default_min_advance_hours")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"0\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settingValue").value("0"))
                .andExpect(jsonPath("$.updatedByUserId").value(admin.getId()));

        // BOOLEAN (case-insensitive -> lowercase)
        mockMvc.perform(patch("/api/v1/settings/allow_student_extensions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"FALSE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settingValue").value("false"))
                .andExpect(jsonPath("$.updatedByUserId").value(admin.getId()))
                .andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_REGEX)));

        // STRING (task_type_priority_order)
        mockMvc.perform(patch("/api/v1/settings/task_type_priority_order")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"TEST, DEFENSE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settingValue").value("TEST,DEFENSE"))
                .andExpect(jsonPath("$.updatedByUserId").value(admin.getId()))
                .andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_REGEX)));

        // Unknown settingKey -> 404
        mockMvc.perform(patch("/api/v1/settings/unknown_setting")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"10\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Invalid INT values -> 400
        for (String badDays : List.of("abc", "-1", "0")) {
            mockMvc.perform(patch("/api/v1/settings/default_max_booking_days")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("settingValue", badDays))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }

        mockMvc.perform(patch("/api/v1/settings/university_pass_max_days")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"0\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/settings/admin_home_min_advance_hours")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"-1\"}"))
                .andExpect(status().isBadRequest());

        // Invalid BOOLEAN value -> 400
        mockMvc.perform(patch("/api/v1/settings/allow_student_extensions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settingValue\":\"yes\"}"))
                .andExpect(status().isBadRequest());

        // Invalid task_type_priority_order values -> 400
        for (String badOrder : List.of(
                "EXHIBITION,UNKNOWN",
                "EXHIBITION,,TEST",
                ",EXHIBITION",
                "EXHIBITION,",
                "EXHIBITION,EXHIBITION",
                "   ",
                "A".repeat(256)
        )) {
            mockMvc.perform(patch("/api/v1/settings/task_type_priority_order")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("settingValue", badOrder))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }
    }

    private long createStorageLocation(String token, Map<String, Object> body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createCategory(String token, String code, String name, String description) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("name", name);
        body.put("description", description);
        MvcResult result = mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private long createTaskType(String token, String code, String name, String description) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("name", name);
        body.put("description", description);
        MvcResult result = mockMvc.perform(post("/api/v1/task-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private long insertTestEquipmentModel(String name, long categoryId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO equipment_models (name, category_id) VALUES (?, ?) RETURNING id",
                Long.class,
                name + " " + UUID.randomUUID().toString().substring(0, 6),
                categoryId
        );
    }

    private static List<Long> extractLongs(JsonNode arrayNode, String fieldName) {
        List<Long> values = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            values.add(node.get(fieldName).asLong());
        }
        return values;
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
                "Ref Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private static List<String> extractStrings(JsonNode arrayNode, String fieldName) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            values.add(node.get(fieldName).asString());
        }
        return values;
    }

    private static void assertSortedByLongField(JsonNode arrayNode, String fieldName) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            ids.add(node.get(fieldName).asLong());
        }
        assertThat(ids).isSorted();
    }
}
