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
import ru.handoff.entity.NotificationType;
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
import ru.handoff.repository.NotificationRepository;
import ru.handoff.repository.RequestExtensionRepository;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RequestCancellationAndExtensionIntegrationTest {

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
    private RequestExtensionRepository requestExtensionRepository;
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
    void cancelApprovedShouldReleaseReservedUnitsAndRestoreCatalogAvailability() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        String uniqueModelName = "CancelModel-" + UUID.randomUUID();
        EquipmentModelEntity model = persistModel(uniqueModelName, category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-C1");
        EquipmentUnitEntity unit = persistUnit(
                model, "INV-C1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        Instant start = now.plus(2, ChronoUnit.DAYS);
        Instant end = now.plus(4, ChronoUnit.DAYS);

        RequestEntity approvedReq = persistRequestWithUnit(student, null, start, end, unit, RequestStatus.APPROVED);
        RequestEntity pendingReq = persistRequestWithoutUnit(student, null, start, end, model, RequestStatus.PENDING);
        RequestEntity issuedReq = persistRequestWithUnit(
                student, null, now.minus(1, ChronoUnit.HOURS), now.plus(4, ChronoUnit.HOURS), unit, RequestStatus.ISSUED);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());

        // Before cancel: unit is occupied on [start, end) -> availableUnitsCount = 0
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", uniqueModelName)
                        .param("startDate", start.toString())
                        .param("endDate", end.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].availableUnitsCount").value(0));

        // Cancel APPROVED -> 200 CANCELLED, assignedUnits empty, request_item_units deleted
        mockMvc.perform(post("/api/v1/requests/{id}/cancel", approvedReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(0)));

        entityManager.flush();
        entityManager.clear();
        assertThat(requestItemUnitRepository.findAssignedUnitsByRequestId(approvedReq.getId())).isEmpty();

        // After cancel: availableUnitsCount is immediately 1
        mockMvc.perform(get("/api/v1/equipment-models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .param("search", uniqueModelName)
                        .param("startDate", start.toString())
                        .param("endDate", end.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].availableUnitsCount").value(1));

        // Cancel PENDING -> 200 CANCELLED
        mockMvc.perform(post("/api/v1/requests/{id}/cancel", pendingReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Cancel ISSUED -> 409 Conflict
        mockMvc.perform(post("/api/v1/requests/{id}/cancel", issuedReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isConflict());
    }

    @Test
    void regularStudentExtensionFromOverdueApproveAndRejectLifecycleShouldPersistNotifications() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("ExtFlow-" + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-E1");
        EquipmentUnitEntity unit1 = persistUnit(
                model, "INV-E1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);
        EquipmentUnitEntity unit2 = persistUnit(
                model, "INV-E2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        Instant oldEnd = now.minus(1, ChronoUnit.HOURS);
        Instant newEnd1 = now.plus(2, ChronoUnit.DAYS);
        Instant newEnd2 = now.plus(4, ChronoUnit.DAYS);

        RequestEntity overdueReq1 = persistRequestWithUnit(
                student, null, now.minus(1, ChronoUnit.DAYS), oldEnd, unit1, RequestStatus.OVERDUE);
        RequestEntity issuedReq2 = persistRequestWithUnit(
                student, null, now.minus(1, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS), unit2, RequestStatus.ISSUED);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        // 1) Student requests extension on OVERDUE -> 201 PENDING, hasPendingExtension=true
        String extBody1 = objectMapper.writeValueAsString(Map.of(
                "newEndDate", newEnd1.toString(),
                "reason", "Не успели снять тесты"
        ));
        MvcResult createExt1 = mockMvc.perform(post("/api/v1/requests/{id}/extensions", overdueReq1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OVERDUE"))
                .andExpect(jsonPath("$.hasPendingExtension").value(true))
                .andExpect(jsonPath("$.extensions", hasSize(1)))
                .andExpect(jsonPath("$.extensions[0].status").value("PENDING"))
                .andReturn();

        JsonNode createExt1Json = objectMapper.readTree(createExt1.getResponse().getContentAsString());
        long extId1 = createExt1Json.get("extensions").get(0).get("id").asLong();

        // Duplicate extension while pending -> 409
        mockMvc.perform(post("/api/v1/requests/{id}/extensions", overdueReq1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody1))
                .andExpect(status().isConflict());

        // 2) Curator approves extension -> 200, endDate updated, OVERDUE -> ISSUED, hasPendingExtension=false
        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/approve", overdueReq1.getId(), extId1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.hasPendingExtension").value(false))
                .andExpect(jsonPath("$.endDate").value(newEnd1.toString()))
                .andExpect(jsonPath("$.extensions[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.extensions[0].reviewedByUserId").value(curator.getId()));

        // Verify EXTENSION_DECISION notification persisted
        Integer notifCountAfterApprove = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE request_id = ? AND notification_type = ?",
                Integer.class,
                overdueReq1.getId(),
                NotificationType.EXTENSION_DECISION.name()
        );
        assertThat(notifCountAfterApprove).isEqualTo(1);

        // 3) Reject branch preserves old endDate and resets hasPendingExtension=false
        String extBody2 = objectMapper.writeValueAsString(Map.of(
                "newEndDate", newEnd2.toString(),
                "reason", "Хотим продлить ещё"
        ));
        MvcResult createExt2 = mockMvc.perform(post("/api/v1/requests/{id}/extensions", issuedReq2.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody2))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasPendingExtension").value(true))
                .andReturn();

        long extId2 = objectMapper.readTree(createExt2.getResponse().getContentAsString())
                .get("extensions").get(0).get("id").asLong();

        Instant req2OldEnd = issuedReq2.getEndDate();
        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/reject", issuedReq2.getId(), extId2)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Оборудование забронировано далее\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.endDate").value(req2OldEnd.toString()))
                .andExpect(jsonPath("$.hasPendingExtension").value(false))
                .andExpect(jsonPath("$.extensions[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.extensions[0].rejectionReason").value("Оборудование забронировано далее"));

        Integer notifCountAfterReject = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE request_id = ? AND notification_type = ?",
                Integer.class,
                issuedReq2.getId(),
                NotificationType.EXTENSION_DECISION.name()
        );
        assertThat(notifCountAfterReject).isEqualTo(1);
    }

    @Test
    void trustedStudentShouldAutoApproveFromOverdueAndFallbackToPendingOnConflict() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity trustedStudent = persistUser(true, true);
        assignRole(trustedStudent, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity otherStudent = persistUser(false, true);
        assignRole(otherStudent, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("ExtTrusted-" + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-ET");
        EquipmentUnitEntity unitFree = persistUnit(
                model, "INV-ET1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);
        EquipmentUnitEntity unitConflicted = persistUnit(
                model, "INV-ET2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        Instant oldEnd = now.minus(1, ChronoUnit.HOURS);
        Instant newEnd = now.plus(2, ChronoUnit.DAYS);

        RequestEntity overdueFreeReq = persistRequestWithUnit(
                trustedStudent, null, now.minus(1, ChronoUnit.DAYS), oldEnd, unitFree, RequestStatus.OVERDUE);

        RequestEntity overdueConflictedReq = persistRequestWithUnit(
                trustedStudent, null, now.minus(1, ChronoUnit.DAYS), oldEnd, unitConflicted, RequestStatus.OVERDUE);
        // Future booking on unitConflicted overlapping (oldEnd, newEnd]
        persistRequestWithUnit(
                otherStudent, null, now.plus(1, ChronoUnit.DAYS), now.plus(3, ChronoUnit.DAYS),
                unitConflicted, RequestStatus.APPROVED);

        entityManager.flush();
        entityManager.clear();

        String trustedToken = jwtService.generateAccessToken(trustedStudent.getId(), trustedStudent.getEmail());
        String body = objectMapper.writeValueAsString(Map.of(
                "newEndDate", newEnd.toString(),
                "reason", "Дополнительное время на монтаж"
        ));

        // Clean -> auto-APPROVED and OVERDUE -> ISSUED
        mockMvc.perform(post("/api/v1/requests/{id}/extensions", overdueFreeReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.endDate").value(newEnd.toString()))
                .andExpect(jsonPath("$.hasPendingExtension").value(false))
                .andExpect(jsonPath("$.extensions[0].status").value("APPROVED"));

        // Occupied unit on (oldEnd, newEnd] -> falls back to PENDING
        mockMvc.perform(post("/api/v1/requests/{id}/extensions", overdueConflictedReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OVERDUE"))
                .andExpect(jsonPath("$.hasPendingExtension").value(true))
                .andExpect(jsonPath("$.extensions[0].status").value("PENDING"));
    }

    @Test
    void personalAdminIdorAccessMatrixAndAllowStudentExtensionsSettingShouldBeEnforced() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity admin = persistUser(true, true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        EventEntity event1 = persistEvent(admin.getId(), now);
        EventEntity event2 = persistEvent(admin.getId(), now);
        UserEntity ec2 = persistUser(false, true);
        assignRole(ec2, RoleCode.EVENT_CURATOR, event2.getId(), now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));

        UserEntity ownerStudent = persistUser(false, true);
        assignRole(ownerStudent, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity otherStudent = persistUser(false, true);
        assignRole(otherStudent, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("ExtSec-" + UUID.randomUUID(), category);
        StorageLocationEntity adminHome = persistLocation(StorageLocationType.ADMIN_HOME, null);
        StorageLocationEntity auditorium = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-ES");
        EquipmentUnitEntity personalUnit = persistUnit(
                model, "INV-ES1-" + UUID.randomUUID(), OwnerInfo.PERSONAL_ADMIN, ConditionStatus.WORKING, adminHome);
        EquipmentUnitEntity uniUnit = persistUnit(
                model, "INV-ES2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, auditorium);

        RequestEntity reqA = persistRequestWithUnit(
                ownerStudent, event1, now.minus(1, ChronoUnit.DAYS), now.plus(2, ChronoUnit.HOURS),
                personalUnit, RequestStatus.ISSUED);
        RequestEntity reqB = persistRequestWithUnit(
                otherStudent, event2, now.minus(1, ChronoUnit.DAYS), now.plus(2, ChronoUnit.HOURS),
                uniUnit, RequestStatus.ISSUED);
        RequestEntity pendingForEvent1 = persistRequestWithoutUnit(
                ownerStudent, event1, now.plus(2, ChronoUnit.DAYS), now.plus(3, ChronoUnit.DAYS),
                model, RequestStatus.PENDING);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String ec2Token = jwtService.generateAccessToken(ec2.getId(), ec2.getEmail());
        String ownerToken = jwtService.generateAccessToken(ownerStudent.getId(), ownerStudent.getEmail());
        String otherToken = jwtService.generateAccessToken(otherStudent.getId(), otherStudent.getEmail());

        String extBody = objectMapper.writeValueAsString(Map.of(
                "newEndDate", now.plus(2, ChronoUnit.DAYS).toString(),
                "reason", "Проверка безопасности"
        ));

        // Foreign CURATOR and foreign STUDENT on POST /extensions -> 403
        mockMvc.perform(post("/api/v1/requests/{id}/extensions", reqA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/extensions", reqA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody))
                .andExpect(status().isForbidden());

        // Foreign STUDENT and foreign EVENT_CURATOR on POST /cancel -> 403
        mockMvc.perform(post("/api/v1/requests/{id}/cancel", pendingForEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/cancel", pendingForEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec2Token))
                .andExpect(status().isForbidden());

        // Create extensions on reqA and reqB
        MvcResult resA = mockMvc.perform(post("/api/v1/requests/{id}/extensions", reqA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody))
                .andExpect(status().isCreated())
                .andReturn();
        long extAId = objectMapper.readTree(resA.getResponse().getContentAsString())
                .get("extensions").get(0).get("id").asLong();

        MvcResult resB = mockMvc.perform(post("/api/v1/requests/{id}/extensions", reqB.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extBody))
                .andExpect(status().isCreated())
                .andReturn();
        long extBId = objectMapper.readTree(resB.getResponse().getContentAsString())
                .get("extensions").get(0).get("id").asLong();

        // IDOR: reqA path with extBId -> 404 for approve and reject
        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/approve", reqA.getId(), extBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/reject", reqA.getId(), extBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"IDOR\"}"))
                .andExpect(status().isNotFound());

        // PERSONAL_ADMIN approve: CURATOR -> 409, ADMIN -> 200
        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/approve", reqA.getId(), extAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/requests/{id}/extensions/{extId}/approve", reqA.getId(), extAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extensions[0].status").value("APPROVED"));

        // allow_student_extensions = false -> 409
        jdbcTemplate.update(
                "UPDATE booking_settings SET setting_value = 'false' WHERE setting_key = 'allow_student_extensions'");
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(post("/api/v1/requests/{id}/extensions", reqA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "newEndDate", now.plus(4, ChronoUnit.DAYS).toString(),
                                "reason", "Отключено настройкой"
                        ))))
                .andExpect(status().isConflict());
    }

    private UserEntity persistUser(boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("req-ce-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("CancelExt Test " + UUID.randomUUID().toString().substring(0, 6));
        user.setTrusted(trusted);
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

    private EventEntity persistEvent(Long createdByUserId, Instant now) {
        Long id = jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "CancelExt Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now.minus(1, ChronoUnit.DAYS)),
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

    private StorageLocationEntity persistLocation(StorageLocationType type, String boxNumber) {
        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(type);
        location.setBuilding(type == StorageLocationType.AUDITORIUM ? "Корпус D" : null);
        location.setRoom(type == StorageLocationType.AUDITORIUM ? "D734" : "Дом администратора");
        location.setSector(type == StorageLocationType.AUDITORIUM ? "Стеллаж A" : null);
        location.setBoxNumber(boxNumber);
        return storageLocationRepository.saveAndFlush(location);
    }

    private EquipmentUnitEntity persistUnit(
            EquipmentModelEntity model,
            String inventoryNumber,
            OwnerInfo ownerInfo,
            ConditionStatus conditionStatus,
            StorageLocationEntity storageLocation
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber(inventoryNumber);
        unit.setOwnerInfo(ownerInfo);
        unit.setConditionStatus(conditionStatus);
        unit.setStorageLocation(storageLocation);
        return equipmentUnitRepository.saveAndFlush(unit);
    }

    private RequestEntity persistRequestWithUnit(
            UserEntity user,
            EventEntity event,
            Instant startDate,
            Instant endDate,
            EquipmentUnitEntity unit,
            RequestStatus status
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setEvent(event);
        req.setPurpose("Тест отмены/продления " + UUID.randomUUID());
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setStatus(status);
        req = requestRepository.saveAndFlush(req);

        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(req);
        item.setModel(unit.getModel());
        item.setQuantity(1);
        item = requestItemRepository.saveAndFlush(item);

        RequestItemUnitEntity link = new RequestItemUnitEntity();
        link.setRequestItem(item);
        link.setUnit(unit);
        requestItemUnitRepository.saveAndFlush(link);

        return req;
    }

    private RequestEntity persistRequestWithoutUnit(
            UserEntity user,
            EventEntity event,
            Instant startDate,
            Instant endDate,
            EquipmentModelEntity model,
            RequestStatus status
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setEvent(event);
        req.setPurpose("Тест отмены без резерва " + UUID.randomUUID());
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setStatus(status);
        req = requestRepository.saveAndFlush(req);

        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(req);
        item.setModel(model);
        item.setQuantity(1);
        requestItemRepository.saveAndFlush(item);

        return req;
    }
}
