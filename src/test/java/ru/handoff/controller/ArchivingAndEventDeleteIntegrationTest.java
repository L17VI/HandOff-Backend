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
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.EventRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ArchivingAndEventDeleteIntegrationTest {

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
    private EquipmentCategoryRepository categoryRepository;

    @Autowired
    private EquipmentModelRepository modelRepository;

    @Autowired
    private EquipmentUnitRepository unitRepository;

    @Autowired
    private StorageLocationRepository storageLocationRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private RequestRepository requestRepository;

    @Autowired
    private RequestItemRepository requestItemRepository;

    @Autowired
    private RequestItemUnitRepository requestItemUnitRepository;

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
    void modelArchiveUnarchivePermissionsVisibilityAndLinkConstraints() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        EquipmentCategoryEntity category = persistCategory();
        StorageLocationEntity location = persistLocation("Корпус A", "A101", "Сектор 1");
        EquipmentModelEntity freeModel = persistModel(category, "Archive Free Model " + shortId());
        EquipmentModelEntity busyModel = persistModel(category, "Archive Busy Model " + shortId());
        EquipmentModelEntity otherModel = persistModel(category, "Archive Other Model " + shortId());
        persistUnit(freeModel, location, "INV-MF-" + shortId());
        EquipmentUnitEntity busyUnit = persistUnit(busyModel, location, "INV-MB-" + shortId());
        persistUnit(otherModel, location, "INV-MO-" + shortId());

        RequestEntity activeRequest = persistRequest(student, null, RequestStatus.PENDING);
        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(activeRequest);
        item.setModel(busyModel);
        item.setQuantity(1);
        requestItemRepository.saveAndFlush(item);

        entityManager.flush();
        entityManager.clear();

        String adminToken = bearer(admin);
        String curatorToken = bearer(curator);
        String studentToken = bearer(student);

        // 401/403/404
        mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", freeModel.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/equipment-models/{id}/unarchive", freeModel.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/equipment-models/{id}/unarchive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());

        // 409 when model participates in active request
        mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", busyModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isConflict());

        // 200 archive + JSON property name + idempotency preserving archivedAt
        MvcResult firstArchive = mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(true))
                .andExpect(jsonPath("$.archived").doesNotExist())
                .andExpect(jsonPath("$.archivedAt").isNotEmpty())
                .andReturn();
        String firstArchivedAt = objectMapper.readTree(firstArchive.getResponse().getContentAsString())
                .get("archivedAt").asString();

        MvcResult secondArchive = mockMvc.perform(post("/api/v1/equipment-models/{id}/archive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(true))
                .andReturn();
        assertThat(objectMapper.readTree(secondArchive.getResponse().getContentAsString())
                .get("archivedAt").asString()).isEqualTo(firstArchivedAt);

        // Catalog visibility: hidden by default, shown to ADMIN & CURATOR with includeArchived=true, hidden for STUDENT
        assertThat(extractIds(mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andReturn())).doesNotContain(freeModel.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).contains(freeModel.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, curatorToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).contains(freeModel.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).doesNotContain(freeModel.getId());

        // New links to archived model -> 409
        mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", freeModel.getId(),
                                "inventoryNumber", "INV-ARCH-" + shortId(),
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", location.getId()
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", freeModel.getId(),
                                "recommendedModelId", otherModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/recommendations")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", otherModel.getId(),
                                "recommendedModelId", freeModel.getId(),
                                "recommendedQuantity", 1
                        ))))
                .andExpect(status().isConflict());

        Instant start = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant end = start.plus(1, ChronoUnit.DAYS);
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "purpose", "Заявка на архивную модель",
                                "usageLocation", "Аудитория A101",
                                "usageLocationType", "UNIVERSITY_BUILDING",
                                "startDate", start.toString(),
                                "endDate", end.toString(),
                                "items", List.of(Map.of("modelId", freeModel.getId(), "quantity", 1))
                        ))))
                .andExpect(status().isConflict());

        // Unarchive + idempotency
        mockMvc.perform(post("/api/v1/equipment-models/{id}/unarchive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.archivedAt").doesNotExist());

        mockMvc.perform(post("/api/v1/equipment-models/{id}/unarchive", freeModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(false));

        assertThat(busyUnit.getId()).isNotNull();
    }

    @Test
    void unitArchiveUnarchiveCatalogExclusionAndManualAssignConflict() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        EquipmentCategoryEntity category = persistCategory();
        StorageLocationEntity loc1 = persistLocation("Корпус A", "A101", "Сектор-1-" + shortId());
        StorageLocationEntity loc2 = persistLocation("Корпус B", "B202", "Сектор-2-" + shortId());
        EquipmentModelEntity model = persistModel(category, "Unit Archive Model " + shortId());
        EquipmentUnitEntity freeUnit = persistUnit(model, loc1, "INV-UF-" + shortId());
        EquipmentUnitEntity extraUnit = persistUnit(model, loc2, "INV-UE-" + shortId());
        EquipmentUnitEntity assignedUnit = persistUnit(model, loc1, "INV-UA-" + shortId());

        RequestEntity approvedRequest = persistRequest(student, null, RequestStatus.APPROVED);
        RequestItemEntity approvedItem = new RequestItemEntity();
        approvedItem.setRequest(approvedRequest);
        approvedItem.setModel(model);
        approvedItem.setQuantity(1);
        requestItemRepository.saveAndFlush(approvedItem);

        RequestItemUnitEntity link = new RequestItemUnitEntity();
        link.setRequestItem(approvedItem);
        link.setUnit(assignedUnit);
        requestItemUnitRepository.saveAndFlush(link);

        RequestEntity pendingRequest = persistRequest(student, null, RequestStatus.PENDING);
        RequestItemEntity pendingItem = new RequestItemEntity();
        pendingItem.setRequest(pendingRequest);
        pendingItem.setModel(model);
        pendingItem.setQuantity(1);
        requestItemRepository.saveAndFlush(pendingItem);

        entityManager.flush();
        entityManager.clear();

        String adminToken = bearer(admin);
        String curatorToken = bearer(curator);

        // RBAC
        mockMvc.perform(post("/api/v1/equipment-units/{id}/archive", freeUnit.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/equipment-units/{id}/archive", freeUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/equipment-units/{id}/unarchive", freeUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/equipment-units/{id}/archive", assignedUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isConflict());

        // Archive free unit -> excluded from default unit list & catalog counts/sectors
        mockMvc.perform(post("/api/v1/equipment-units/{id}/archive", extraUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(true))
                .andExpect(jsonPath("$.archivedAt").isNotEmpty());

        assertThat(extractIds(mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("modelId", model.getId().toString()))
                .andExpect(status().isOk()).andReturn())).doesNotContain(extraUnit.getId());

        assertThat(extractIds(mockMvc.perform(get("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("modelId", model.getId().toString())
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).contains(extraUnit.getId());

        MvcResult cardResult = mockMvc.perform(get("/api/v1/equipment-models/{id}", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode card = objectMapper.readTree(cardResult.getResponse().getContentAsString());
        assertThat(card.get("totalWorkingUnits").asInt()).isEqualTo(2);
        assertThat(card.get("availableUnitsCount").asInt()).isEqualTo(2);
        assertThat(card.get("storageSectors").toString()).doesNotContain(loc2.getSector());

        // Assigning archived unit in approve -> 409
        mockMvc.perform(post("/api/v1/requests/{id}/approve", pendingRequest.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "unitAssignments", List.of(Map.of(
                                        "requestItemId", pendingItem.getId(),
                                        "unitIds", List.of(extraUnit.getId())
                                ))
                        ))))
                .andExpect(status().isConflict());

        // Unarchive fails with 409 when storage location is archived
        mockMvc.perform(post("/api/v1/storage-locations/{id}/archive", loc2.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(true));

        mockMvc.perform(post("/api/v1/equipment-units/{id}/unarchive", extraUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isConflict());

        // Unarchive location, then unit -> succeeds
        mockMvc.perform(post("/api/v1/storage-locations/{id}/unarchive", loc2.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/equipment-units/{id}/unarchive", extraUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.archivedAt").doesNotExist());

        // Unarchive fails with 409 when model is archived
        mockMvc.perform(post("/api/v1/equipment-units/{id}/archive", extraUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
        jdbcTemplate.update("UPDATE equipment_models SET is_archived = TRUE, archived_at = NOW() WHERE id = ?",
                model.getId());
        entityManager.clear();

        mockMvc.perform(post("/api/v1/equipment-units/{id}/unarchive", extraUnit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    void storageLocationArchiveUnarchiveAndUnitAssignmentConstraints() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        EquipmentCategoryEntity category = persistCategory();
        StorageLocationEntity occupiedLocation = persistLocation("Корпус C", "C301", "Сектор 3");
        StorageLocationEntity emptyLocation = persistLocation("Корпус C", "C302", "Сектор 4");
        EquipmentModelEntity model = persistModel(category, "Loc Archive Model " + shortId());
        EquipmentUnitEntity unit = persistUnit(model, occupiedLocation, "INV-LC-" + shortId());

        entityManager.flush();
        entityManager.clear();

        String adminToken = bearer(admin);
        String curatorToken = bearer(curator);

        // RBAC
        mockMvc.perform(post("/api/v1/storage-locations/{id}/archive", emptyLocation.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/storage-locations/{id}/archive", emptyLocation.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/storage-locations/{id}/unarchive", emptyLocation.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/storage-locations/{id}/archive", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());

        // 409 when non-archived units exist
        mockMvc.perform(post("/api/v1/storage-locations/{id}/archive", occupiedLocation.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isConflict());

        // Archive empty location -> 200
        mockMvc.perform(post("/api/v1/storage-locations/{id}/archive", emptyLocation.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(true))
                .andExpect(jsonPath("$.archivedAt").isNotEmpty());

        // Filtering with includeArchived
        assertThat(extractIds(mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andReturn())).doesNotContain(emptyLocation.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/storage-locations")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).contains(emptyLocation.getId());

        // Create/Update unit with archived location -> 409
        mockMvc.perform(post("/api/v1/equipment-units")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model.getId(),
                                "inventoryNumber", "INV-LOC-NEW-" + shortId(),
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", emptyLocation.getId()
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/v1/equipment-units/{id}", unit.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", model.getId(),
                                "inventoryNumber", unit.getInventoryNumber(),
                                "ownerInfo", "UNIVERSITY",
                                "requiresUniversityPass", false,
                                "conditionStatus", "WORKING",
                                "storageLocationId", emptyLocation.getId(),
                                "isBookingBlocked", false
                        ))))
                .andExpect(status().isConflict());

        // Unarchive -> 200
        mockMvc.perform(post("/api/v1/storage-locations/{id}/unarchive", emptyLocation.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.archivedAt").doesNotExist());
    }

    @Test
    void eventArchiveUnarchiveVisibilityRoleConstraintsAndDelete() throws Exception {
        UserEntity admin = persistUserWithRole(RoleCode.ADMIN, null);
        UserEntity curator = persistUserWithRole(RoleCode.CURATOR, null);
        UserEntity student = persistUserWithRole(RoleCode.STUDENT, null);
        EquipmentCategoryEntity category = persistCategory();
        StorageLocationEntity location = persistLocation("Корпус D", "D101", "Сектор 5");
        EquipmentModelEntity model = persistModel(category, "Event Archive Model " + shortId());
        persistUnit(model, location, "INV-EV-" + shortId());

        EventEntity freeEvent = persistEvent("Free Event " + shortId(), admin.getId());
        EventEntity referencedEvent = persistEvent("Referenced Event " + shortId(), admin.getId());
        persistUserRole(student, RoleCode.EVENT_CURATOR, freeEvent.getId(),
                Instant.now().plus(10, ChronoUnit.DAYS));
        persistRequest(student, referencedEvent, RequestStatus.PENDING);

        entityManager.flush();
        entityManager.clear();

        String adminToken = bearer(admin);
        String curatorToken = bearer(curator);
        String studentToken = bearer(student);

        // Archive/Unarchive RBAC
        mockMvc.perform(post("/api/v1/events/{id}/archive", freeEvent.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/events/{id}/archive", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/events/{id}/unarchive", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, studentToken))
                .andExpect(status().isForbidden());

        // CURATOR can archive & unarchive
        mockMvc.perform(post("/api/v1/events/{id}/archive", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(true))
                .andExpect(jsonPath("$.archived").doesNotExist())
                .andExpect(jsonPath("$.archivedAt").isNotEmpty());

        // Visibility: hidden by default, shown to ADMIN/CURATOR with includeArchived=true, hidden for STUDENT
        assertThat(extractIds(mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk()).andReturn())).doesNotContain(freeEvent.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).contains(freeEvent.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, curatorToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).contains(freeEvent.getId());
        assertThat(extractIds(mockMvc.perform(get("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .param("includeArchived", "true"))
                .andExpect(status().isOk()).andReturn())).doesNotContain(freeEvent.getId());

        // New request & EVENT_CURATOR assignment on archived event -> 409
        Instant start = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant end = start.plus(1, ChronoUnit.DAYS);
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "eventId", freeEvent.getId(),
                                "purpose", "Заявка на архивное мероприятие",
                                "usageLocation", "Зал",
                                "usageLocationType", "UNIVERSITY_BUILDING",
                                "startDate", start.toString(),
                                "endDate", end.toString(),
                                "items", List.of(Map.of("modelId", model.getId(), "quantity", 1))
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/users/{id}/roles", student.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "roleCode", "EVENT_CURATOR",
                                "eventId", freeEvent.getId(),
                                "validUntil", Instant.now().plus(7, ChronoUnit.DAYS).toString()
                        ))))
                .andExpect(status().isConflict());

        // Unarchive by ADMIN
        mockMvc.perform(post("/api/v1/events/{id}/unarchive", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.archivedAt").doesNotExist());

        // DELETE /api/v1/events/{id}
        mockMvc.perform(delete("/api/v1/events/{id}", freeEvent.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/events/{id}", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/events/{id}", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, curatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/events/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/events/{id}", referencedEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isConflict());

        // ADMIN deletes free event -> 204 and cascades user_roles
        mockMvc.perform(delete("/api/v1/events/{id}", freeEvent.getId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isNoContent());

        assertThat(eventRepository.findById(freeEvent.getId())).isEmpty();
        Integer remainingRoleRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_roles WHERE event_id = ?", Integer.class, freeEvent.getId());
        assertThat(remainingRoleRows).isZero();
    }

    private List<Long> extractIds(MvcResult result) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.valueStream().map(node -> node.get("id").asLong()).toList();
    }

    private String bearer(UserEntity user) {
        return "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail());
    }

    private UserEntity persistUserWithRole(RoleCode roleCode, Long eventId) {
        UserEntity user = new UserEntity();
        user.setEmail("arch-" + roleCode.name().toLowerCase() + "-" + shortId() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Test " + roleCode.name());
        user.setActive(true);
        user.setTrusted(false);
        UserEntity saved = userRepository.save(user);
        persistUserRole(saved, roleCode, eventId,
                roleCode == RoleCode.EVENT_CURATOR ? Instant.now().plus(10, ChronoUnit.DAYS) : null);
        return saved;
    }

    private void persistUserRole(UserEntity user, RoleCode roleCode, Long eventId, Instant validUntil) {
        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(Instant.now().minus(1, ChronoUnit.HOURS));
        grant.setValidUntil(validUntil);
        userRoleRepository.save(grant);
    }

    private EquipmentCategoryEntity persistCategory() {
        EquipmentCategoryEntity cat = new EquipmentCategoryEntity();
        cat.setCode("CAT_" + shortId());
        cat.setName("Category " + shortId());
        return categoryRepository.save(cat);
    }

    private StorageLocationEntity persistLocation(String building, String room, String sector) {
        StorageLocationEntity loc = new StorageLocationEntity();
        loc.setLocationType(StorageLocationType.AUDITORIUM);
        loc.setBuilding(building);
        loc.setRoom(room);
        loc.setSector(sector);
        loc.setBoxNumber("Box-1");
        return storageLocationRepository.save(loc);
    }

    private EquipmentModelEntity persistModel(EquipmentCategoryEntity category, String name) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName(name);
        model.setCategory(category);
        model.setBookingBlocked(false);
        return modelRepository.save(model);
    }

    private EquipmentUnitEntity persistUnit(
            EquipmentModelEntity model,
            StorageLocationEntity location,
            String inventoryNumber
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setStorageLocation(location);
        unit.setInventoryNumber(inventoryNumber);
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setBookingBlocked(false);
        unit.setRequiresUniversityPass(false);
        return unitRepository.save(unit);
    }

    private EventEntity persistEvent(String title, Long creatorId) {
        EventEntity event = new EventEntity();
        event.setTitle(title);
        event.setEventType(EventType.INTERNAL);
        event.setVenue("Зал 1");
        event.setStartDate(Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        event.setEndDate(Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        event.setCreatedByUserId(creatorId);
        return eventRepository.save(event);
    }

    private RequestEntity persistRequest(UserEntity user, EventEntity event, RequestStatus status) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setEvent(event);
        req.setPurpose("Test request");
        req.setUsageLocation("Ауд. 101");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(Instant.now().plus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        req.setEndDate(Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        req.setStatus(status);
        return requestRepository.save(req);
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
