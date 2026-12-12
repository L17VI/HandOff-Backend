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
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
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
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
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
class EquipmentUnitControllerIntegrationTest {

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
    private StorageLocationRepository storageLocationRepository;

    @Autowired
    private EquipmentUnitRepository equipmentUnitRepository;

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
    void securityMatrixShouldEnforce401AndRolePermissionsIncludingExpiredEventCurator() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null, null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity activeEventCurator = persistUserWithRole(
                RoleCode.EVENT_CURATOR, eventId, Instant.now().plus(2, ChronoUnit.DAYS));
        UserEntity expiredEventCurator = persistUserWithRole(
                RoleCode.EVENT_CURATOR, eventId, Instant.now().minus(1, ChronoUnit.MINUTES));
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null, null);

        EquipmentModelEntity model = persistModel("Sec Unit Model", false);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        EquipmentUnitEntity existingUnit = persistUnit(
                model, "INV-SEC-" + UUID.randomUUID().toString().substring(0, 8),
                OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, location, false, null);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String activeEventCuratorToken = jwtService.generateAccessToken(
                activeEventCurator.getId(), activeEventCurator.getEmail());
        String expiredEventCuratorToken = jwtService.generateAccessToken(
                expiredEventCurator.getId(), expiredEventCurator.getEmail());
        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        String createJson = objectMapper.writeValueAsString(Map.of(
                "modelId", model.getId(),
                "inventoryNumber", "INV-NEW-" + UUID.randomUUID().toString().substring(0, 8),
                "ownerInfo", "UNIVERSITY",
                "requiresUniversityPass", false,
                "conditionStatus", "WORKING",
                "storageLocationId", location.getId()
        ));
        String updateJson = objectMapper.writeValueAsString(Map.of(
                "modelId", model.getId(),
                "inventoryNumber", existingUnit.getInventoryNumber(),
                "ownerInfo", "UNIVERSITY",
                "requiresUniversityPass", false,
                "conditionStatus", "WORKING",
                "storageLocationId", location.getId(),
                "isBookingBlocked", false
        ));

        // 1. Anonymous without token -> 401 on GET, POST, PUT
        mockMvc.perform(get("/api/v1/equipment-units"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/equipment-units").contentType(MediaType.APPLICATION_JSON).content(createJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(put("/api/v1/equipment-units/{id}", existingUnit.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(updateJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. STUDENT and expired EVENT_CURATOR -> 403 on GET, POST, PUT
        for (String forbiddenGetToken : List.of(studentToken, expiredEventCuratorToken)) {
            mockMvc.perform(get("/api/v1/equipment-units")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + forbiddenGetToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));

            mockMvc.perform(post("/api/v1/equipment-units")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + forbiddenGetToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));

            mockMvc.perform(put("/api/v1/equipment-units/{id}", existingUnit.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + forbiddenGetToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 3. CURATOR and active EVENT_CURATOR -> 200 on GET, 403 on POST and PUT
        for (String readerToken : List.of(curatorToken, activeEventCuratorToken)) {
            mockMvc.perform(get("/api/v1/equipment-units")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + readerToken))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));

            mockMvc.perform(post("/api/v1/equipment-units")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + readerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));

            mockMvc.perform(put("/api/v1/equipment-units/{id}", existingUnit.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + readerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateJson))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // 4. ADMIN -> 200 on GET, 201 on POST, 200 on PUT
        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        MvcResult created = mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isCreated())
                .andReturn();
        long createdId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(put("/api/v1/equipment-units/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson.replace(existingUnit.getInventoryNumber(), "INV-UPD-" + createdId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(createdId));
    }

    @Test
    void createUpdateValidationConflictsAnd404ShouldPersistAndEnforceBusinessRules() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, null);
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        EquipmentModelEntity model1 = persistModel("Проектор Epson EB-685W", false);
        EquipmentModelEntity model2 = persistModel("Кабель HDMI 15м", false);
        StorageLocationEntity loc1 = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        StorageLocationEntity loc2 = persistLocation(
                StorageLocationType.ADMIN_HOME, null, "Дом администратора", null, null);

        String inv1 = "INV-32-" + UUID.randomUUID().toString().substring(0, 8);
        String inv2 = "INV-32B-" + UUID.randomUUID().toString().substring(0, 8);

        // 1. POST creates unit with normalized fields and unblocked initial state
        Map<String, Object> createBody = new LinkedHashMap<>();
        createBody.put("modelId", model1.getId());
        createBody.put("inventoryNumber", "  " + inv1 + "  ");
        createBody.put("serialNumber", "   ");
        createBody.put("ownerInfo", "UNIVERSITY");
        createBody.put("requiresUniversityPass", true);
        createBody.put("conditionStatus", "WORKING");
        createBody.put("conditionNotes", "  Новый экземпляр  ");
        createBody.put("storageLocationId", loc1.getId());

        MvcResult createResult = mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.modelId").value(model1.getId()))
                .andExpect(jsonPath("$.modelName").value(model1.getName()))
                .andExpect(jsonPath("$.inventoryNumber").value(inv1))
                .andExpect(jsonPath("$.serialNumber").value(nullValue()))
                .andExpect(jsonPath("$.ownerInfo").value("UNIVERSITY"))
                .andExpect(jsonPath("$.requiresUniversityPass").value(true))
                .andExpect(jsonPath("$.conditionStatus").value("WORKING"))
                .andExpect(jsonPath("$.conditionNotes").value("Новый экземпляр"))
                .andExpect(jsonPath("$.storageLocation.id").value(loc1.getId()))
                .andExpect(jsonPath("$.storageLocation.boxNumber").value("Коробка 1"))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_UTC_REGEX)))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        assertThat(createdJson.has("isBookingBlocked")).isTrue();
        assertThat(createdJson.has("bookingBlocked")).isFalse();
        long unit1Id = createdJson.get("id").asLong();

        // Create second unit for duplicate inventoryNumber PUT tests
        MvcResult secondResult = mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model2.getId(),
                                "inventoryNumber", inv2,
                                "ownerInfo", "PERSONAL_ADMIN",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc2.getId()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long unit2Id = objectMapper.readTree(secondResult.getResponse().getContentAsString()).get("id").asLong();

        // 2. 409 Conflict on POST with case-insensitive duplicate inventoryNumber
        mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", inv1.toLowerCase(),
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc1.getId()
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 3. PUT transitions to DEFECTIVE and blocks with blockReason
        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", inv1.toLowerCase(),
                                "serialNumber", "  SN-1001  ",
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", true,
                                "conditionStatus", "DEFECTIVE",
                                "conditionNotes", "Треснул корпус",
                                "storageLocationId", loc2.getId(),
                                "isBookingBlocked", true,
                                "blockReason", "  После спора по возврату  "
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inventoryNumber").value(inv1.toLowerCase()))
                .andExpect(jsonPath("$.serialNumber").value("SN-1001"))
                .andExpect(jsonPath("$.conditionStatus").value("DEFECTIVE"))
                .andExpect(jsonPath("$.conditionNotes").value("Треснул корпус"))
                .andExpect(jsonPath("$.storageLocation.id").value(loc2.getId()))
                .andExpect(jsonPath("$.isBookingBlocked").value(true))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value("После спора по возврату"));

        // 4. PUT transitions to WRITTEN_OFF and unblocking resets blockReason to null
        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", inv1,
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WRITTEN_OFF",
                                "storageLocationId", loc1.getId(),
                                "isBookingBlocked", false,
                                "blockReason", "Устаревшая причина должна сброситься"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditionStatus").value("WRITTEN_OFF"))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.blockReason").value(nullValue()));

        entityManager.flush();
        entityManager.clear();
        EquipmentUnitEntity reloaded = equipmentUnitRepository.findWithDetailsById(unit1Id).orElseThrow();
        assertThat(reloaded.getConditionStatus()).isEqualTo(ConditionStatus.WRITTEN_OFF);
        assertThat(reloaded.isBookingBlocked()).isFalse();
        assertThat(reloaded.getBlockReason()).isNull();

        // 5. 409 Conflict on PUT colliding with another unit's inventoryNumber
        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model2.getId(),
                                "inventoryNumber", inv1.toLowerCase(),
                                "ownerInfo", "PERSONAL_ADMIN",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc2.getId(),
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 6. 400 Bad Request: isBookingBlocked=true without blockReason / blank blockReason
        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", inv1,
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc1.getId(),
                                "isBookingBlocked", true,
                                "blockReason", "   "
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 7. 404 Not Found: non-existent id, modelId, storageLocationId
        mockMvc.perform(put("/api/v1/equipment-units/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", inv1,
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc1.getId(),
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", 9999999L,
                                "inventoryNumber", "INV-NO-MODEL-" + UUID.randomUUID(),
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc1.getId()
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", "INV-NO-LOC-" + UUID.randomUUID(),
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", 9999999L
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", 9999999L,
                                "inventoryNumber", inv1,
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", loc1.getId(),
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model1.getId(),
                                "inventoryNumber", inv1,
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", 9999999L,
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isNotFound());
    }

    @Test
    void getUnitsShouldFilterByFieldsAndAvailabilityIntervalWithRequestStatuses() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null, null);
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        EquipmentModelEntity activeModel = persistModel("Active Filter Model", false);
        EquipmentModelEntity otherModel = persistModel("Other Filter Model", false);
        EquipmentModelEntity blockedModel = persistModel("Blocked Filter Model", true);

        StorageLocationEntity locA = persistLocation(
                StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        StorageLocationEntity locB = persistLocation(
                StorageLocationType.ADMIN_HOME, null, "Дом администратора", null, null);

        String prefix = UUID.randomUUID().toString().substring(0, 6);
        EquipmentUnitEntity freeApprovedWindowUnit = persistUnit(
                activeModel, "INV-FREE-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity approvedOccupied = persistUnit(
                activeModel, "INV-APPR-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity issuedOccupied = persistUnit(
                activeModel, "INV-ISS-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity overdueOccupied = persistUnit(
                activeModel, "INV-OVD-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity pendingOnly = persistUnit(
                activeModel, "INV-PEND-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity cancelledOnly = persistUnit(
                activeModel, "INV-CANC-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity returnedOnly = persistUnit(
                activeModel, "INV-RET-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity nonOverlappingApproved = persistUnit(
                activeModel, "INV-NONOVL-" + prefix, OwnerInfo.PERSONAL_ADMIN, true, ConditionStatus.WORKING, locB, false, null);
        EquipmentUnitEntity nonOverlappingAfterApproved = persistUnit(
                activeModel, "INV-NONOVLAFT-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity defectiveUnit = persistUnit(
                activeModel, "INV-DEF-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.DEFECTIVE, locA, false, null);
        EquipmentUnitEntity blockedUnit = persistUnit(
                activeModel, "INV-BLK-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, true, "Blocked");
        EquipmentUnitEntity unitOfBlockedModel = persistUnit(
                blockedModel, "INV-MODBLK-" + prefix, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, locA, false, null);
        EquipmentUnitEntity otherModelUnit = persistUnit(
                otherModel, "INV-OTH-" + prefix, OwnerInfo.EXTERNAL, false, ConditionStatus.WORKING, locB, false, null);

        Instant queryFrom = Instant.parse("2026-12-20T09:00:00Z");
        Instant queryTo = Instant.parse("2026-12-20T18:00:00Z");

        // Overlapping reservations
        insertRequestUnitReservation(student.getId(), activeModel.getId(), approvedOccupied.getId(),
                "APPROVED", Instant.parse("2026-12-20T08:00:00Z"), Instant.parse("2026-12-20T12:00:00Z"));
        insertRequestUnitReservation(student.getId(), activeModel.getId(), issuedOccupied.getId(),
                "ISSUED", Instant.parse("2026-12-20T17:00:00Z"), Instant.parse("2026-12-21T10:00:00Z"));
        insertRequestUnitReservation(student.getId(), activeModel.getId(), overdueOccupied.getId(),
                "OVERDUE", Instant.parse("2026-12-19T09:00:00Z"), Instant.parse("2026-12-20T09:01:00Z"));

        // Non-blocking statuses on overlapping interval
        insertRequestUnitReservation(student.getId(), activeModel.getId(), pendingOnly.getId(),
                "PENDING", queryFrom, queryTo);
        insertRequestUnitReservation(student.getId(), activeModel.getId(), cancelledOnly.getId(),
                "CANCELLED", queryFrom, queryTo);
        insertRequestUnitReservation(student.getId(), activeModel.getId(), returnedOnly.getId(),
                "RETURNED", queryFrom, queryTo);

        // Non-overlapping APPROVED reservations (exact adjacent boundaries: ends at queryFrom or starts at queryTo)
        insertRequestUnitReservation(student.getId(), activeModel.getId(), nonOverlappingApproved.getId(),
                "APPROVED", Instant.parse("2026-12-19T09:00:00Z"), queryFrom);
        insertRequestUnitReservation(student.getId(), activeModel.getId(), nonOverlappingAfterApproved.getId(),
                "APPROVED", queryTo, Instant.parse("2026-12-21T09:00:00Z"));

        entityManager.flush();
        entityManager.clear();

        // 1. Filter by modelId, conditionStatus, ownerInfo, storageLocationId
        MvcResult filtered = mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", activeModel.getId().toString())
                        .param("conditionStatus", "DEFECTIVE")
                        .param("ownerInfo", "UNIVERSITY")
                        .param("storageLocationId", locA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(defectiveUnit.getId()))
                .andReturn();
        assertSortedById(objectMapper.readTree(filtered.getResponse().getContentAsString()));

        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", otherModel.getId().toString())
                        .param("ownerInfo", "EXTERNAL")
                        .param("storageLocationId", locB.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(otherModelUnit.getId()));

        // 2. Availability window using date-only (2026-12-20 -> 09:00:00Z..18:00:00Z) on activeModel
        MvcResult freeActiveResult = mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", activeModel.getId().toString())
                        .param("freeFrom", "2026-12-20")
                        .param("freeTo", "2026-12-20"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode freeActiveJson = objectMapper.readTree(freeActiveResult.getResponse().getContentAsString());
        assertSortedById(freeActiveJson);
        assertThat(extractIds(freeActiveJson)).containsExactlyInAnyOrder(
                freeApprovedWindowUnit.getId(),
                pendingOnly.getId(),
                cancelledOnly.getId(),
                returnedOnly.getId(),
                nonOverlappingApproved.getId(),
                nonOverlappingAfterApproved.getId()
        );
        assertThat(extractIds(freeActiveJson)).doesNotContain(
                approvedOccupied.getId(),
                issuedOccupied.getId(),
                overdueOccupied.getId(),
                defectiveUnit.getId(),
                blockedUnit.getId()
        );

        // 3. Unit whose model has isBookingBlocked=true must be excluded when freeFrom/freeTo is passed
        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", blockedModel.getId().toString())
                        .param("freeFrom", "2026-12-20T09:00:00Z")
                        .param("freeTo", "2026-12-20T18:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Without freeFrom/freeTo, the unit of a blocked model is still returned for audit/admin listing
        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", blockedModel.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(unitOfBlockedModel.getId()));

        // 4. 400 Bad Request for invalid freeFrom/freeTo combinations
        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("freeFrom", "2026-12-20"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("freeTo", "2026-12-20"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("freeFrom", "2026-12-20T18:00:00Z")
                        .param("freeTo", "2026-12-20T18:00:00Z"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("freeFrom", "2026-12-21")
                        .param("freeTo", "2026-12-20"))
                .andExpect(status().isBadRequest());

        assertThat(admin.getId()).isNotNull();
    }

    private UserEntity persistUserWithRole(RoleCode roleCode, Long eventId, Instant validUntil) {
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
        grant.setValidUntil(validUntil);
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
                "EqUnit Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private EquipmentModelEntity persistModel(String name, boolean bookingBlocked) {
        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName(name + " " + UUID.randomUUID().toString().substring(0, 6));
        model.setCategory(category);
        model.setBookingBlocked(bookingBlocked);
        model.setBlockReason(bookingBlocked ? "Blocked model for test" : null);
        return equipmentModelRepository.saveAndFlush(model);
    }

    private StorageLocationEntity persistLocation(
            StorageLocationType type,
            String building,
            String room,
            String sector,
            String boxNumber
    ) {
        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(type);
        location.setBuilding(building);
        location.setRoom(room);
        location.setSector(sector);
        location.setBoxNumber(boxNumber);
        return storageLocationRepository.saveAndFlush(location);
    }

    private EquipmentUnitEntity persistUnit(
            EquipmentModelEntity model,
            String inventoryNumber,
            OwnerInfo ownerInfo,
            boolean requiresUniversityPass,
            ConditionStatus conditionStatus,
            StorageLocationEntity storageLocation,
            boolean bookingBlocked,
            String blockReason
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber(inventoryNumber);
        unit.setOwnerInfo(ownerInfo);
        unit.setRequiresUniversityPass(requiresUniversityPass);
        unit.setConditionStatus(conditionStatus);
        unit.setStorageLocation(storageLocation);
        unit.setBookingBlocked(bookingBlocked);
        unit.setBlockReason(blockReason);
        return equipmentUnitRepository.saveAndFlush(unit);
    }

    private void insertRequestUnitReservation(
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
                "Тест занятости " + status + " " + UUID.randomUUID()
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

    private static List<Long> extractIds(JsonNode arrayNode) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            ids.add(node.get("id").asLong());
        }
        return ids;
    }

    private static void assertSortedById(JsonNode arrayNode) {
        List<Long> ids = extractIds(arrayNode);
        assertThat(ids).isSorted();
    }
}
