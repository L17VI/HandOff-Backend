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
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.TaskTypeEntity;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RequestReadIntegrationTest {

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
    void roleVisibilityMatrixAndIdorAndBoxNumberHidingShouldBeEnforcedInPostgres() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity admin = persistUser(true, true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);

        EventEntity event1 = persistEvent(admin.getId(), now);
        EventEntity event2 = persistEvent(admin.getId(), now);

        UserEntity eventCurator1 = persistUser(false, true);
        assignRole(eventCurator1, RoleCode.EVENT_CURATOR, event1.getId(),
                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));

        UserEntity student1 = persistUser(false, true);
        assignRole(student1, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student2 = persistUser(false, true);
        assignRole(student2, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("ReadModel " + UUID.randomUUID(), category);
        StorageLocationEntity loc = persistLocation("Коробка-Секрет-Read");
        EquipmentUnitEntity unit = persistUnit(model, "INV-READ-" + UUID.randomUUID(), loc);

        Instant start = now.plus(7, ChronoUnit.DAYS);
        Instant end = start.plus(4, ChronoUnit.HOURS);

        // student1: PENDING without event; student1: APPROVED for event1 (with assigned unit);
        // student2: PENDING for event1; student2: PENDING for event2; eventCurator1: own PENDING without event.
        RequestEntity s1Pending = persistRequest(
                student1, null, null, RequestStatus.PENDING, false, null, start, end, now.minus(5, ChronoUnit.MINUTES), model, null);
        RequestEntity s1ApprovedEvent1 = persistRequest(
                student1, event1, null, RequestStatus.APPROVED, false, null, start, end, now.minus(4, ChronoUnit.MINUTES), model, unit);
        RequestEntity s2Event1 = persistRequest(
                student2, event1, null, RequestStatus.PENDING, false, null, start, end, now.minus(3, ChronoUnit.MINUTES), model, null);
        RequestEntity s2Event2 = persistRequest(
                student2, event2, null, RequestStatus.PENDING, false, null, start, end, now.minus(2, ChronoUnit.MINUTES), model, null);
        RequestEntity ecOwnNoEvent = persistRequest(
                eventCurator1, null, null, RequestStatus.PENDING, false, null, start, end, now.minus(1, ChronoUnit.MINUTES), model, null);

        entityManager.flush();
        entityManager.clear();

        String student1Token = jwtService.generateAccessToken(student1.getId(), student1.getEmail());
        String student2Token = jwtService.generateAccessToken(student2.getId(), student2.getEmail());
        String ec1Token = jwtService.generateAccessToken(eventCurator1.getId(), eventCurator1.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        // 1. STUDENT visibility & mine=false -> 403
        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + student1Token)
                        .param("mine", "false"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        MvcResult studentList = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + student1Token)
                        .param("modelId", model.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andReturn();
        List<Long> studentVisibleIds = extractIds(studentList);
        assertThat(studentVisibleIds).containsExactly(s1ApprovedEvent1.getId(), s1Pending.getId());

        // Verify boxNumber hidden in PENDING and exposed in APPROVED
        JsonNode studentJson = objectMapper.readTree(studentList.getResponse().getContentAsString());
        assertThat(studentJson.get(0).get("items").get(0).get("assignedUnits")).hasSize(1);
        assertThat(studentJson.get(0).get("items").get(0).get("assignedUnits").get(0)
                .get("storageLocation").get("boxNumber").asString()).isEqualTo("Коробка-Секрет-Read");
        assertThat(studentJson.get(1).get("items").get(0).get("assignedUnits")).isEmpty();

        // 2. EVENT_CURATOR sees own (including own without event!) + assigned event1, excludes event2 and s1Pending
        MvcResult ecList = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token)
                        .param("modelId", model.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andReturn();
        assertThat(extractIds(ecList))
                .containsExactly(ecOwnNoEvent.getId(), s2Event1.getId(), s1ApprovedEvent1.getId());

        // EVENT_CURATOR with mine=true sees only own
        MvcResult ecMineList = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token)
                        .param("mine", "true")
                        .param("modelId", model.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andReturn();
        assertThat(extractIds(ecMineList)).containsExactly(ecOwnNoEvent.getId());

        // 3. CURATOR & ADMIN see all 5, and with mine=true see 0 (since neither created any)
        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", model.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)));

        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("modelId", model.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)));

        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("mine", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // 4. IDOR matrix on GET /api/v1/requests/{id}
        mockMvc.perform(get("/api/v1/requests/{id}", s1Pending.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + student2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/requests/{id}", s1Pending.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/requests/{id}", s2Event2.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/requests/{id}", 9999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // Allowed GET /{id}: owner, assigned EVENT_CURATOR, CURATOR, ADMIN
        MvcResult pendingByOwner = mockMvc.perform(get("/api/v1/requests/{id}", s1Pending.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(0)))
                .andReturn();
        assertThat(pendingByOwner.getResponse().getContentAsString()).doesNotContain("boxNumber", "Коробка-Секрет-Read");

        mockMvc.perform(get("/api/v1/requests/{id}", s2Event1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(s2Event1.getId()));

        mockMvc.perform(get("/api/v1/requests/{id}", s1ApprovedEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber")
                        .value("Коробка-Секрет-Read"));

        mockMvc.perform(get("/api/v1/requests/{id}", s2Event2.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(s2Event2.getId()));
    }

    @Test
    void pendingPrioritySortingAndFiltersShouldWorkAgainstPostgres() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity modelA = persistModel("FilterModelA " + UUID.randomUUID(), category);
        EquipmentModelEntity modelB = persistModel("FilterModelB " + UUID.randomUUID(), category);

        List<TaskTypeEntity> taskTypes = taskTypeRepository.findAllByOrderByIdAsc();
        TaskTypeEntity exhibition = taskTypes.stream().filter(t -> "EXHIBITION".equals(t.getCode())).findFirst().orElseThrow();
        TaskTypeEntity defense = taskTypes.stream().filter(t -> "DEFENSE".equals(t.getCode())).findFirst().orElseThrow();
        TaskTypeEntity testTask = taskTypes.stream().filter(t -> "TEST".equals(t.getCode())).findFirst().orElseThrow();

        Instant windowStart = now.plus(10, ChronoUnit.DAYS);
        Instant windowEnd = windowStart.plus(4, ChronoUnit.HOURS);
        Instant otherStart = now.plus(20, ChronoUnit.DAYS);
        Instant otherEnd = otherStart.plus(4, ChronoUnit.HOURS);

        // PENDING requests created in reverse priority order to verify EXHIBITION > DEFENSE > TEST + createdAt ASC
        RequestEntity pTest = persistRequest(
                student, null, testTask, RequestStatus.PENDING, false, null, windowStart, windowEnd, now.minus(30, ChronoUnit.MINUTES), modelA, null);
        RequestEntity pDefenseLater = persistRequest(
                student, null, defense, RequestStatus.PENDING, false, null, windowStart, windowEnd, now.minus(10, ChronoUnit.MINUTES), modelA, null);
        RequestEntity pDefenseEarlier = persistRequest(
                student, null, defense, RequestStatus.PENDING, false, null, windowStart, windowEnd, now.minus(20, ChronoUnit.MINUTES), modelA, null);
        RequestEntity pExhibition = persistRequest(
                student, null, exhibition, RequestStatus.PENDING, false, null, windowStart, windowEnd, now.minus(5, ChronoUnit.MINUTES), modelA, null);
        RequestEntity pNullTask = persistRequest(
                student, null, null, RequestStatus.PENDING, false, null, otherStart, otherEnd, now.minus(40, ChronoUnit.MINUTES), modelB, null);

        // Return verification & extension filters
        RequestEntity returnedUnverified = persistRequest(
                student, null, testTask, RequestStatus.RETURNED, false, null, windowStart, windowEnd, now.minus(3, ChronoUnit.MINUTES), modelA, null);
        RequestEntity returnedVerified = persistRequest(
                student, null, testTask, RequestStatus.RETURNED, false, curator.getId(), windowStart, windowEnd, now.minus(2, ChronoUnit.MINUTES), modelA, null);
        RequestEntity issuedWithPendingExt = persistRequest(
                student, null, testTask, RequestStatus.ISSUED, true, null, windowStart, windowEnd, now.minus(1, ChronoUnit.MINUTES), modelB, null);

        entityManager.flush();
        entityManager.clear();

        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        // 1. PENDING queue order for modelA: EXHIBITION -> DEFENSE(earlier) -> DEFENSE(later) -> TEST
        MvcResult pendingQueue = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("status", "PENDING")
                        .param("modelId", modelA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andReturn();
        assertThat(extractIds(pendingQueue)).containsExactly(
                pExhibition.getId(), pDefenseEarlier.getId(), pDefenseLater.getId(), pTest.getId());

        // 2. needsReturnVerification=true -> only RETURNED && receivedByUserId IS NULL (scope via modelA)
        MvcResult unverifiedRes = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("needsReturnVerification", "true")
                        .param("modelId", modelA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].isReturnVerified").value(false))
                .andReturn();
        assertThat(extractIds(unverifiedRes)).containsExactly(returnedUnverified.getId());

        // 3. needsReturnVerification=false excludes returnedUnverified, includes returnedVerified
        MvcResult notNeedingVerification = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("needsReturnVerification", "false")
                        .param("status", "RETURNED")
                        .param("modelId", modelA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].isReturnVerified").value(true))
                .andReturn();
        assertThat(extractIds(notNeedingVerification)).containsExactly(returnedVerified.getId());

        // 4. hasPendingExtension=true
        MvcResult extRes = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("hasPendingExtension", "true")
                        .param("modelId", modelB.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andReturn();
        assertThat(extractIds(extRes)).containsExactly(issuedWithPendingExt.getId());

        // 5. dateFrom..dateTo overlap filter on modelB separates windowStart vs otherStart
        MvcResult dateFiltered = mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("modelId", modelB.getId().toString())
                        .param("dateFrom", otherStart.minus(1, ChronoUnit.DAYS).toString())
                        .param("dateTo", otherEnd.plus(1, ChronoUnit.DAYS).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andReturn();
        assertThat(extractIds(dateFiltered)).containsExactly(pNullTask.getId());

        // 6. Invalid dateTo < dateFrom and invalid taskTypeId=0 -> 400
        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("dateFrom", otherEnd.toString())
                        .param("dateTo", otherStart.toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("taskTypeId", "0"))
                .andExpect(status().isBadRequest());
    }

    private List<Long> extractIds(MvcResult result) throws Exception {
        JsonNode array = objectMapper.readTree(result.getResponse().getContentAsString());
        List<Long> ids = new ArrayList<>(array.size());
        for (JsonNode node : array) {
            ids.add(node.get("id").asLong());
        }
        return ids;
    }

    private UserEntity persistUser(boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("req-read-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Read Test " + UUID.randomUUID().toString().substring(0, 6));
        user.setTrusted(trusted);
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private void assignRole(
            UserEntity user,
            RoleCode roleCode,
            Long eventId,
            Instant validFrom,
            Instant validUntil
    ) {
        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        grant.setValidUntil(validUntil);
        userRoleRepository.saveAndFlush(grant);
    }

    private EventEntity persistEvent(Long createdByUserId, Instant now) {
        Long id = jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "Read Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(10, ChronoUnit.DAYS)),
                createdByUserId
        );
        return eventRepository.findById(id).orElseThrow();
    }

    private EquipmentModelEntity persistModel(String name, EquipmentCategoryEntity category) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName(name);
        model.setCategory(category);
        return equipmentModelRepository.saveAndFlush(model);
    }

    private StorageLocationEntity persistLocation(String boxNumber) {
        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(StorageLocationType.AUDITORIUM);
        location.setBuilding("Корпус D");
        location.setRoom("D734");
        location.setSector("Стеллаж A");
        location.setBoxNumber(boxNumber);
        return storageLocationRepository.saveAndFlush(location);
    }

    private EquipmentUnitEntity persistUnit(
            EquipmentModelEntity model,
            String inventoryNumber,
            StorageLocationEntity storageLocation
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber(inventoryNumber);
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setStorageLocation(storageLocation);
        return equipmentUnitRepository.saveAndFlush(unit);
    }

    private RequestEntity persistRequest(
            UserEntity user,
            EventEntity event,
            TaskTypeEntity taskType,
            RequestStatus status,
            boolean hasPendingExtension,
            Long receivedByUserId,
            Instant startDate,
            Instant endDate,
            Instant createdAt,
            EquipmentModelEntity model,
            EquipmentUnitEntity assignedUnit
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setEvent(event);
        req.setTaskType(taskType);
        req.setPurpose("Тест чтения " + UUID.randomUUID());
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setStatus(status);
        req.setHasPendingExtension(hasPendingExtension);
        req.setReceivedByUserId(receivedByUserId);
        req.setCreatedAt(createdAt);
        req = requestRepository.saveAndFlush(req);

        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(req);
        item.setModel(model);
        item.setQuantity(1);
        item = requestItemRepository.saveAndFlush(item);

        if (assignedUnit != null) {
            RequestItemUnitEntity link = new RequestItemUnitEntity();
            link.setRequestItem(item);
            link.setUnit(assignedUnit);
            requestItemUnitRepository.saveAndFlush(link);
        }

        return req;
    }
}
