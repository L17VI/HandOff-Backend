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
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentRecommendationRepository;
import ru.handoff.repository.RoleRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RecommendationControllerIntegrationTest {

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
    private EquipmentModelRepository equipmentModelRepository;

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
    void securityMatrixShouldEnforce401AndAdminOnly403OnPostAndDelete() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCurator = persistUserWithRole(RoleCode.EVENT_CURATOR, eventId);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity sourceModel = persistModel("Rec Source Model", category);
        EquipmentModelEntity recommendedModel = persistModel("Rec Target Model", category);

        EquipmentRecommendationEntity existing = new EquipmentRecommendationEntity();
        existing.setSourceModel(sourceModel);
        existing.setRecommendedModel(recommendedModel);
        existing.setRecommendedQuantity(1);
        existing.setMandatoryHint(false);
        existing = recommendationRepository.saveAndFlush(existing);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCurator.getId(), eventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String createJson = objectMapper.writeValueAsString(Map.of(
                "sourceCategoryId", category.getId(),
                "recommendedModelId", recommendedModel.getId(),
                "recommendedQuantity", 1
        ));

        // 1. Anonymous -> 401
        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(delete("/api/v1/recommendations/{id}", existing.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT, CURATOR, EVENT_CURATOR -> 403
        for (String nonAdminToken : List.of(studentToken, curatorToken, eventCuratorToken)) {
            mockMvc.perform(post("/api/v1/recommendations")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));

            mockMvc.perform(delete("/api/v1/recommendations/{id}", existing.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + nonAdminToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. ADMIN -> 201 and 204
        MvcResult created = mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isCreated())
                .andReturn();
        long createdId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(delete("/api/v1/recommendations/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void createByCategoryAndModelDeleteAndValidationErrorsShouldBehaveCorrectly() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity sourceModel = persistModel("Проектор RecSrc", category);
        EquipmentModelEntity recommendedModel = persistModel("Кабель RecTarget", category);

        // 1. POST by sourceCategoryId (omitted isMandatoryHint -> false, blank note -> null)
        Map<String, Object> categoryBody = new LinkedHashMap<>();
        categoryBody.put("sourceCategoryId", category.getId());
        categoryBody.put("recommendedModelId", recommendedModel.getId());
        categoryBody.put("recommendedQuantity", 2);
        categoryBody.put("note", "   ");

        MvcResult catResult = mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(categoryBody)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sourceType").value("CATEGORY"))
                .andExpect(jsonPath("$.sourceCategoryId").value(category.getId()))
                .andExpect(jsonPath("$.sourceModelId").value(nullValue()))
                .andExpect(jsonPath("$.recommendedModelId").value(recommendedModel.getId()))
                .andExpect(jsonPath("$.recommendedModelName").value(recommendedModel.getName()))
                .andExpect(jsonPath("$.recommendedQuantity").value(2))
                .andExpect(jsonPath("$.isMandatoryHint").value(false))
                .andExpect(jsonPath("$.mandatoryHint").doesNotExist())
                .andExpect(jsonPath("$.note").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_UTC_REGEX)))
                .andReturn();

        JsonNode catJson = objectMapper.readTree(catResult.getResponse().getContentAsString());
        assertThat(catJson.has("isMandatoryHint")).isTrue();
        assertThat(catJson.has("mandatoryHint")).isFalse();
        long catRecId = catJson.get("id").asLong();

        // 2. POST by sourceModelId (isMandatoryHint = true, trimmed note)
        MvcResult modelResult = mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1,
                                "isMandatoryHint", true,
                                "note", "  Для подключения к ноутбуку  "
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sourceType").value("MODEL"))
                .andExpect(jsonPath("$.sourceCategoryId").value(nullValue()))
                .andExpect(jsonPath("$.sourceModelId").value(sourceModel.getId()))
                .andExpect(jsonPath("$.recommendedModelId").value(recommendedModel.getId()))
                .andExpect(jsonPath("$.isMandatoryHint").value(true))
                .andExpect(jsonPath("$.note").value("Для подключения к ноутбуку"))
                .andReturn();
        long modelRecId = objectMapper.readTree(modelResult.getResponse().getContentAsString()).get("id").asLong();

        entityManager.flush();
        entityManager.clear();
        assertThat(recommendationRepository.findById(catRecId)).isPresent();
        assertThat(recommendationRepository.findById(modelRecId)).isPresent();

        // 3. 409 Conflict on duplicate category and model recommendations
        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(categoryBody)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 4. DELETE removes recommendation and repeat DELETE returns 404
        mockMvc.perform(delete("/api/v1/recommendations/{id}", modelRecId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/v1/recommendations/{id}", modelRecId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Re-creating the deleted recommendation succeeds
        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isCreated());

        // 5. 400 Bad Request: both filled, neither filled, self-reference, recommendedQuantity < 1
        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceCategoryId", category.getId(),
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", sourceModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 0
                        ))))
                .andExpect(status().isBadRequest());

        // 6. 404 Not Found: non-existent category/model/recommendedModel
        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceCategoryId", 9999999L,
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", 9999999L,
                                "recommendedModelId", recommendedModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", sourceModel.getId(),
                                "recommendedModelId", 9999999L,
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isNotFound());
    }

    @Test
    void listRecommendationsShouldEnforceAuthSupportAllFiltersSerializeIsMandatoryHintAndValidateParams()
            throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        List<EquipmentCategoryEntity> categories = categoryRepository.findAllByOrderByIdAsc();
        EquipmentCategoryEntity cat1 = categories.get(0);
        EquipmentCategoryEntity cat2 = categories.get(1);

        EquipmentModelEntity srcModel = persistModel("List Rec Src", cat1);
        EquipmentModelEntity recModel1 = persistModel("List Rec Target 1", cat2);
        EquipmentModelEntity recModel2 = persistModel("List Rec Target 2", cat2);

        EquipmentRecommendationEntity catRec = new EquipmentRecommendationEntity();
        catRec.setSourceCategory(cat1);
        catRec.setRecommendedModel(recModel1);
        catRec.setRecommendedQuantity(2);
        catRec.setMandatoryHint(true);
        catRec.setNote("К категории");
        catRec = recommendationRepository.saveAndFlush(catRec);

        EquipmentRecommendationEntity modelRec = new EquipmentRecommendationEntity();
        modelRec.setSourceModel(srcModel);
        modelRec.setRecommendedModel(recModel2);
        modelRec.setRecommendedQuantity(1);
        modelRec.setMandatoryHint(false);
        modelRec.setNote("К модели");
        modelRec = recommendationRepository.saveAndFlush(modelRec);

        entityManager.flush();
        entityManager.clear();

        // 401 without token
        mockMvc.perform(get("/api/v1/recommendations"))
                .andExpect(status().isUnauthorized());

        // 200 for STUDENT and ADMIN without filters (ordered by id)
        for (String token : List.of(studentToken, adminToken)) {
            MvcResult allResult = mockMvc.perform(get("/api/v1/recommendations")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode allJson = objectMapper.readTree(allResult.getResponse().getContentAsString());
            long prevId = Long.MIN_VALUE;
            boolean foundCat = false;
            boolean foundModel = false;
            for (JsonNode node : allJson) {
                long id = node.get("id").asLong();
                assertThat(id).isGreaterThan(prevId);
                prevId = id;
                assertThat(node.has("isMandatoryHint")).isTrue();
                assertThat(node.has("mandatoryHint")).isFalse();
                if (id == catRec.getId()) {
                    foundCat = true;
                    assertThat(node.get("sourceType").asString()).isEqualTo("CATEGORY");
                    assertThat(node.get("isMandatoryHint").asBoolean()).isTrue();
                } else if (id == modelRec.getId()) {
                    foundModel = true;
                    assertThat(node.get("sourceType").asString()).isEqualTo("MODEL");
                    assertThat(node.get("isMandatoryHint").asBoolean()).isFalse();
                }
            }
            assertThat(foundCat).isTrue();
            assertThat(foundModel).isTrue();
        }

        // Filter by sourceType=CATEGORY + sourceCategoryId
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceType", "CATEGORY")
                        .param("sourceCategoryId", String.valueOf(cat1.getId()))
                        .param("recommendedModelId", String.valueOf(recModel1.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(catRec.getId()))
                .andExpect(jsonPath("$[0].sourceType").value("CATEGORY"))
                .andExpect(jsonPath("$[0].sourceCategoryId").value(cat1.getId()))
                .andExpect(jsonPath("$[0].sourceModelId").value(nullValue()))
                .andExpect(jsonPath("$[0].isMandatoryHint").value(true));

        // Filter by sourceType=MODEL + sourceModelId
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceType", "MODEL")
                        .param("sourceModelId", String.valueOf(srcModel.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(modelRec.getId()))
                .andExpect(jsonPath("$[0].sourceType").value("MODEL"))
                .andExpect(jsonPath("$[0].sourceModelId").value(srcModel.getId()))
                .andExpect(jsonPath("$[0].sourceCategoryId").value(nullValue()))
                .andExpect(jsonPath("$[0].isMandatoryHint").value(false));

        // Filter by recommendedModelId alone
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("recommendedModelId", String.valueOf(recModel2.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(modelRec.getId()));

        // 400 on non-positive IDs
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceCategoryId", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceModelId", "-1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("recommendedModelId", "0"))
                .andExpect(status().isBadRequest());

        // 400 on incompatible filters
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceCategoryId", String.valueOf(cat1.getId()))
                        .param("sourceModelId", String.valueOf(srcModel.getId())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceType", "CATEGORY")
                        .param("sourceModelId", String.valueOf(srcModel.getId())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("sourceType", "MODEL")
                        .param("sourceCategoryId", String.valueOf(cat1.getId())))
                .andExpect(status().isBadRequest());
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
                "Rec Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private EquipmentModelEntity persistModel(String name, EquipmentCategoryEntity category) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName(name + " " + UUID.randomUUID().toString().substring(0, 6));
        model.setCategory(category);
        return equipmentModelRepository.saveAndFlush(model);
    }
}
