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
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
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
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RequestStatusHistoryRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import ru.handoff.service.RequestLifecycleMaintenanceService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RequestHistoryAndDisputeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private EntityManager entityManager;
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
    private RequestStatusHistoryRepository requestStatusHistoryRepository;
    @Autowired
    private RequestLifecycleMaintenanceService maintenanceService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @Test
    void fullLifecycleAndDisputeAutoResolutionReopenShouldRecordCompleteHistory() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDate startDay = LocalDate.ofInstant(now.plus(3, ChronoUnit.DAYS), ZoneOffset.UTC);
        LocalDate endDay = startDay.plusDays(1);

        UserEntity admin = persistUser("Админ Тестов", false, true);
        assignRole(admin, RoleCode.ADMIN, now.minus(1, ChronoUnit.DAYS));
        UserEntity curator = persistUser("Куратор Тестов", true, true);
        assignRole(curator, RoleCode.CURATOR, now.minus(1, ChronoUnit.DAYS));
        UserEntity student = persistUser("Студент Владелец", false, true);
        assignRole(student, RoleCode.STUDENT, now.minus(1, ChronoUnit.DAYS));
        UserEntity otherStudent = persistUser("Чужой Студент", false, true);
        assignRole(otherStudent, RoleCode.STUDENT, now.minus(1, ChronoUnit.DAYS));

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("HistoryModel " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation("Box-Hist-1");
        EquipmentUnitEntity unit = persistUnit(model, "INV-HIST-" + UUID.randomUUID(), location);

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String otherStudentToken = jwtService.generateAccessToken(otherStudent.getId(), otherStudent.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        // 1. Create -> null -> PENDING
        String createBody = objectMapper.writeValueAsString(Map.of(
                "purpose", "Полный цикл истории",
                "usageLocation", "D412",
                "usageLocationType", "UNIVERSITY_BUILDING",
                "startDate", startDay.toString(),
                "endDate", endDay.toString(),
                "items", List.of(Map.of("modelId", model.getId(), "quantity", 1))
        ));
        MvcResult createResult = mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.statusHistory[0].fromStatus").value(nullValue()))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$.statusHistory[0].changedByUserId").value(student.getId()))
                .andExpect(jsonPath("$.statusHistory[0].changedByFullName").value("Студент Владелец"))
                .andReturn();

        long requestId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asLong();

        // 2. Approve -> PENDING -> APPROVED
        mockMvc.perform(post("/api/v1/requests/{id}/approve", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // Shift start date to today so pickup is allowed
        RequestEntity persisted = requestRepository.findById(requestId).orElseThrow();
        persisted.setStartDate(now.minus(1, ChronoUnit.HOURS));
        persisted.setEndDate(now.plus(1, ChronoUnit.DAYS));
        requestRepository.saveAndFlush(persisted);
        entityManager.flush();
        entityManager.clear();

        // 3. Pickup -> APPROVED -> ISSUED
        mockMvc.perform(post("/api/v1/requests/{id}/pickup", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        // 4. Return without issues -> ISSUED -> RETURNED
        mockMvc.perform(post("/api/v1/requests/{id}/return", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasIssues\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));

        // 5. Verify return with 2 issues -> RETURNED -> DISPUTE
        String verifyBody = objectMapper.writeValueAsString(Map.of(
                "isComplete", false,
                "issues", List.of(
                        Map.of("unitId", unit.getId(), "issueType", "MISSING_PART", "description", "Нет кабеля"),
                        Map.of("unitId", unit.getId(), "issueType", "DAMAGE", "description", "Сколы на корпусе")
                )
        ));
        MvcResult verifyResult = mockMvc.perform(post("/api/v1/requests/{id}/verify-return", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTE"))
                .andExpect(jsonPath("$.returnIssues", hasSize(2)))
                .andReturn();

        JsonNode verifyJson = objectMapper.readTree(verifyResult.getResponse().getContentAsString());
        long issue1Id = verifyJson.get("returnIssues").get(0).get("id").asLong();
        long issue2Id = verifyJson.get("returnIssues").get(1).get("id").asLong();

        // 6. Resolve 1st issue -> stays DISPUTE
        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", requestId, issue1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true,\"resolutionNotes\":\"Кабель найден\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTE"));

        // 7. Resolve 2nd issue -> auto DISPUTE -> RETURNED
        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", requestId, issue2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true,\"resolutionNotes\":\"Корпус отремонтирован\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));

        // 8. Reopen 2nd issue -> auto RETURNED -> DISPUTE
        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", requestId, issue2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":false,\"resolutionNotes\":\"Обнаружен повторный дефект\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTE"))
                .andExpect(jsonPath("$.statusHistory", hasSize(7)));

        // Security / IDOR checks on GET /api/v1/requests/{id}/history
        mockMvc.perform(get("/api/v1/requests/{id}/history", requestId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/requests/{id}/history", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherStudentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/requests/{id}/history", 999999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/requests/{id}/history", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)));
        mockMvc.perform(get("/api/v1/requests/{id}/history", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)));

        // Owner verifies chronological history order & actors
        MvcResult historyResult = mockMvc.perform(get("/api/v1/requests/{id}/history", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[0].fromStatus").value(nullValue()))
                .andExpect(jsonPath("$[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].changedByUserId").value(student.getId()))
                .andExpect(jsonPath("$[1].fromStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].toStatus").value("APPROVED"))
                .andExpect(jsonPath("$[1].changedByUserId").value(curator.getId()))
                .andExpect(jsonPath("$[2].fromStatus").value("APPROVED"))
                .andExpect(jsonPath("$[2].toStatus").value("ISSUED"))
                .andExpect(jsonPath("$[2].changedByUserId").value(student.getId()))
                .andExpect(jsonPath("$[3].fromStatus").value("ISSUED"))
                .andExpect(jsonPath("$[3].toStatus").value("RETURNED"))
                .andExpect(jsonPath("$[3].changedByUserId").value(student.getId()))
                .andExpect(jsonPath("$[4].fromStatus").value("RETURNED"))
                .andExpect(jsonPath("$[4].toStatus").value("DISPUTE"))
                .andExpect(jsonPath("$[4].changedByUserId").value(curator.getId()))
                .andExpect(jsonPath("$[5].fromStatus").value("DISPUTE"))
                .andExpect(jsonPath("$[5].toStatus").value("RETURNED"))
                .andExpect(jsonPath("$[5].changedByUserId").value(admin.getId()))
                .andExpect(jsonPath("$[5].comment").value("Корпус отремонтирован"))
                .andExpect(jsonPath("$[6].fromStatus").value("RETURNED"))
                .andExpect(jsonPath("$[6].toStatus").value("DISPUTE"))
                .andExpect(jsonPath("$[6].changedByUserId").value(admin.getId()))
                .andExpect(jsonPath("$[6].comment").value("Обнаружен повторный дефект"))
                .andReturn();

        JsonNode historyArray = objectMapper.readTree(historyResult.getResponse().getContentAsString());
        for (JsonNode entry : historyArray) {
            assertThat(entry.get("changedAt").asString()).isNotBlank();
        }
    }

    @Test
    void rejectCancelAutoApproveAndSystemTransitionsShouldRecordHistory() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDate startDay = LocalDate.ofInstant(now.plus(4, ChronoUnit.DAYS), ZoneOffset.UTC);
        LocalDate endDay = startDay.plusDays(1);

        UserEntity curator = persistUser("Куратор Ревью", true, true);
        assignRole(curator, RoleCode.CURATOR, now.minus(1, ChronoUnit.DAYS));
        UserEntity regularStudent = persistUser("Обычный Студент", false, true);
        assignRole(regularStudent, RoleCode.STUDENT, now.minus(1, ChronoUnit.DAYS));
        UserEntity trustedStudent = persistUser("Доверенный Студент", true, true);
        assignRole(trustedStudent, RoleCode.STUDENT, now.minus(1, ChronoUnit.DAYS));

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("HistAutoModel " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation("Box-Hist-2");
        EquipmentUnitEntity unit = persistUnit(model, "INV-HIST2-" + UUID.randomUUID(), location);

        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String regularToken = jwtService.generateAccessToken(regularStudent.getId(), regularStudent.getEmail());
        String trustedToken = jwtService.generateAccessToken(trustedStudent.getId(), trustedStudent.getEmail());

        String createBody = objectMapper.writeValueAsString(Map.of(
                "purpose", "Проверка reject/cancel/auto",
                "usageLocation", "D401",
                "usageLocationType", "UNIVERSITY_BUILDING",
                "startDate", startDay.toString(),
                "endDate", endDay.toString(),
                "items", List.of(Map.of("modelId", model.getId(), "quantity", 1))
        ));

        // Reject
        long rejectReqId = objectMapper.readTree(mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + regularToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/v1/requests/{id}/reject", rejectReqId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Нет свободных рук\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusHistory", hasSize(2)))
                .andExpect(jsonPath("$.statusHistory[1].fromStatus").value("PENDING"))
                .andExpect(jsonPath("$.statusHistory[1].toStatus").value("REJECTED"))
                .andExpect(jsonPath("$.statusHistory[1].changedByUserId").value(curator.getId()))
                .andExpect(jsonPath("$.statusHistory[1].comment").value("Нет свободных рук"));

        // Trusted auto-approve + Cancel
        long trustedReqId = objectMapper.readTree(mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.statusHistory", hasSize(1)))
                .andExpect(jsonPath("$.statusHistory[0].fromStatus").value(nullValue()))
                .andExpect(jsonPath("$.statusHistory[0].toStatus").value("APPROVED"))
                .andExpect(jsonPath("$.statusHistory[0].comment").value("Auto-approved for trusted user"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/v1/requests/{id}/cancel", trustedReqId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.statusHistory", hasSize(2)))
                .andExpect(jsonPath("$.statusHistory[1].fromStatus").value("APPROVED"))
                .andExpect(jsonPath("$.statusHistory[1].toStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.statusHistory[1].changedByUserId").value(trustedStudent.getId()));

        // System maintenance transitions: OVERDUE & EXPIRED (changedByUserId == null)
        RequestEntity issuedPast = persistRequestWithUnit(
                regularStudent, unit, now.minus(2, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS), RequestStatus.ISSUED);
        RequestEntity pendingPast = persistRequestWithUnit(
                regularStudent, unit, now.minus(2, ChronoUnit.HOURS), now.plus(2, ChronoUnit.HOURS), RequestStatus.PENDING);
        RequestEntity approvedPast = persistRequestWithUnit(
                regularStudent, unit, now.minus(3, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS), RequestStatus.APPROVED);

        entityManager.flush();
        maintenanceService.processOverdueRequests();
        maintenanceService.processExpiredRequests();
        entityManager.flush();
        entityManager.clear();

        var overdueHistory = requestStatusHistoryRepository
                .findByRequestIdInOrderByChangedAtAscIdAsc(List.of(issuedPast.getId()));
        assertThat(overdueHistory).hasSize(1);
        assertThat(overdueHistory.getFirst().getFromStatus()).isEqualTo(RequestStatus.ISSUED);
        assertThat(overdueHistory.getFirst().getToStatus()).isEqualTo(RequestStatus.OVERDUE);
        assertThat(overdueHistory.getFirst().getChangedByUser()).isNull();

        var pendingExpHistory = requestStatusHistoryRepository
                .findByRequestIdInOrderByChangedAtAscIdAsc(List.of(pendingPast.getId()));
        assertThat(pendingExpHistory).hasSize(1);
        assertThat(pendingExpHistory.getFirst().getFromStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(pendingExpHistory.getFirst().getToStatus()).isEqualTo(RequestStatus.EXPIRED);
        assertThat(pendingExpHistory.getFirst().getChangedByUser()).isNull();

        var approvedExpHistory = requestStatusHistoryRepository
                .findByRequestIdInOrderByChangedAtAscIdAsc(List.of(approvedPast.getId()));
        assertThat(approvedExpHistory).hasSize(1);
        assertThat(approvedExpHistory.getFirst().getFromStatus()).isEqualTo(RequestStatus.APPROVED);
        assertThat(approvedExpHistory.getFirst().getToStatus()).isEqualTo(RequestStatus.EXPIRED);
        assertThat(approvedExpHistory.getFirst().getChangedByUser()).isNull();
    }

    private UserEntity persistUser(String fullName, boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("hist-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("P@ssword!" + UUID.randomUUID()));
        user.setFullName(fullName);
        user.setTrusted(trusted);
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private void assignRole(UserEntity user, RoleCode roleCode, Instant validFrom) {
        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setValidFrom(validFrom);
        userRoleRepository.saveAndFlush(grant);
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
        location.setSector("Стеллаж H");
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

    private RequestEntity persistRequestWithUnit(
            UserEntity user,
            EquipmentUnitEntity unit,
            Instant startDate,
            Instant endDate,
            RequestStatus status
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setPurpose("Системный переход " + UUID.randomUUID());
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
}
