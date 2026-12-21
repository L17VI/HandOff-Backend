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
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.ReturnIssueType;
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
import ru.handoff.repository.ReturnIssueRepository;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RequestHandoverIntegrationTest {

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
    private ReturnIssueRepository returnIssueRepository;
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
    void happyPathPickupReturnAndVerifyReturnShouldWorkEndToEnd() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("HandoverHappy " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-H1");
        EquipmentUnitEntity unit = persistUnit(
                model, "INV-H1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        RequestEntity futureApproved = persistApprovedRequest(
                student, null, now.plus(2, ChronoUnit.DAYS), now.plus(3, ChronoUnit.DAYS), unit);
        RequestEntity todayApproved = persistApprovedRequest(
                student, null, now.minus(1, ChronoUnit.HOURS), now.plus(4, ChronoUnit.HOURS), unit);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());

        // Pickup before start date -> 409
        mockMvc.perform(post("/api/v1/requests/{id}/pickup", futureApproved.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isConflict());

        // Pickup on start date -> 200 ISSUED
        mockMvc.perform(post("/api/v1/requests/{id}/pickup", todayApproved.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.issuedByUserId").value(student.getId()))
                .andExpect(jsonPath("$.actualIssuedAt").isNotEmpty());

        // Return without issues -> 200 RETURNED, isReturnVerified = false
        mockMvc.perform(post("/api/v1/requests/{id}/return", todayApproved.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasIssues\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.isReturnVerified").value(false))
                .andExpect(jsonPath("$.receivedByUserId").value(nullValue()))
                .andExpect(jsonPath("$.actualReturnedAt").isNotEmpty());

        // Appears in needsReturnVerification=true queue
        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("needsReturnVerification", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(todayApproved.getId().intValue())));

        // Verify return isComplete=true -> 200 RETURNED, isReturnVerified = true
        mockMvc.perform(post("/api/v1/requests/{id}/verify-return", todayApproved.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isComplete\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.isReturnVerified").value(true))
                .andExpect(jsonPath("$.receivedByUserId").value(curator.getId()));

        // Disappears from needsReturnVerification=true queue
        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .param("needsReturnVerification", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem(todayApproved.getId().intValue()))));

        // Second verify-return -> 409 Conflict
        mockMvc.perform(post("/api/v1/requests/{id}/verify-return", todayApproved.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isComplete\":true}"))
                .andExpect(status().isConflict());
    }

    @Test
    void verifyReturnWithDefectAndAdminResolutionShouldPersistJsonbAndAutoReturn() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity admin = persistUser(true, true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("HandoverDefect " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-H2");
        EquipmentUnitEntity unit = persistUnit(
                model, "INV-H2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        RequestEntity returnedReq = persistRequestWithStatus(
                student, null, now.minus(2, ChronoUnit.HOURS), now.plus(3, ChronoUnit.HOURS), unit, RequestStatus.RETURNED);
        returnedReq.setActualIssuedAt(now.minus(1, ChronoUnit.HOURS));
        returnedReq.setIssuedByUserId(student.getId());
        returnedReq.setActualReturnedAt(now.minus(10, ChronoUnit.MINUTES));
        requestRepository.saveAndFlush(returnedReq);

        entityManager.flush();
        entityManager.clear();

        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        String verifyDefectBody = objectMapper.writeValueAsString(Map.of(
                "isComplete", false,
                "issues", List.of(Map.of(
                        "unitId", unit.getId(),
                        "issueType", "MISSING_PART",
                        "description", "Отсутствует HDMI-кабель",
                        "photoUrls", List.of("https://cdn.example.com/cable.jpg", "issues/box.png")
                ))
        ));

        MvcResult verifyResult = mockMvc.perform(post("/api/v1/requests/{id}/verify-return", returnedReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyDefectBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTE"))
                .andExpect(jsonPath("$.isReturnVerified").value(false))
                .andExpect(jsonPath("$.receivedByUserId").value(curator.getId()))
                .andExpect(jsonPath("$.returnIssues", hasSize(1)))
                .andExpect(jsonPath("$.returnIssues[0].issueType").value("MISSING_PART"))
                .andExpect(jsonPath("$.returnIssues[0].isResolved").value(false))
                .andExpect(jsonPath("$.returnIssues[0].photoUrls[0]").value("https://cdn.example.com/cable.jpg"))
                .andExpect(jsonPath("$.returnIssues[0].photoUrls[1]").value("issues/box.png"))
                .andReturn();

        JsonNode verifyJson = objectMapper.readTree(verifyResult.getResponse().getContentAsString());
        long issueId = verifyJson.get("returnIssues").get(0).get("id").asLong();

        // Verify JSONB persisted in DB
        entityManager.flush();
        entityManager.clear();
        ReturnIssueEntity savedIssue = returnIssueRepository.findByIdAndRequestId(issueId, returnedReq.getId()).orElseThrow();
        assertThat(savedIssue.getPhotoUrls()).containsExactly("https://cdn.example.com/cable.jpg", "issues/box.png");

        // Resolve by ADMIN -> sole issue resolved, auto-transitions DISPUTE -> RETURNED
        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", returnedReq.getId(), issueId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true,\"resolutionNotes\":\"Студент возместил кабель\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.returnIssues", hasSize(1)))
                .andExpect(jsonPath("$.returnIssues[0].isResolved").value(true))
                .andExpect(jsonPath("$.returnIssues[0].resolutionNotes").value("Студент возместил кабель"))
                .andExpect(jsonPath("$.statusHistory[?(@.fromStatus=='DISPUTE' && @.toStatus=='RETURNED')]", hasSize(1)));
    }

    @Test
    void studentReturnWithIssuesFromOverdueShouldCreateDispute() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("HandoverOverdue " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-H3");
        EquipmentUnitEntity unit = persistUnit(
                model, "INV-H3-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        RequestEntity overdueReq = persistRequestWithStatus(
                student, null, now.minus(2, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS), unit, RequestStatus.OVERDUE);
        overdueReq.setActualIssuedAt(now.minus(1, ChronoUnit.DAYS));
        overdueReq.setIssuedByUserId(student.getId());
        requestRepository.saveAndFlush(overdueReq);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String body = objectMapper.writeValueAsString(Map.of(
                "hasIssues", true,
                "issues", List.of(Map.of(
                        "unitId", unit.getId(),
                        "issueType", "DAMAGE",
                        "description", "Треснул корпус при транспортировке",
                        "photoUrls", List.of("issues/crack.jpg")
                ))
        ));

        mockMvc.perform(post("/api/v1/requests/{id}/return", overdueReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTE"))
                .andExpect(jsonPath("$.returnIssues", hasSize(1)))
                .andExpect(jsonPath("$.returnIssues[0].reportedByUserId").value(student.getId()))
                .andExpect(jsonPath("$.returnIssues[0].issueType").value("DAMAGE"));
    }

    @Test
    void studentReturnWithIssuesResolvedByAdminShouldBeVerifiedAndNotInVerificationQueue() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity admin = persistUser(true, true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("HandoverDisputeVerify " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-H5");
        EquipmentUnitEntity unit = persistUnit(
                model, "INV-H5-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        RequestEntity issuedReq = persistRequestWithStatus(
                student, null, now.minus(2, ChronoUnit.HOURS), now.plus(3, ChronoUnit.HOURS), unit, RequestStatus.ISSUED);
        issuedReq.setActualIssuedAt(now.minus(1, ChronoUnit.HOURS));
        issuedReq.setIssuedByUserId(student.getId());
        requestRepository.saveAndFlush(issuedReq);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        String returnBody = objectMapper.writeValueAsString(Map.of(
                "hasIssues", true,
                "issues", List.of(Map.of(
                        "unitId", unit.getId(),
                        "issueType", "DAMAGE",
                        "description", "Повреждена крышка",
                        "photoUrls", List.of()
                ))
        ));

        MvcResult returnResult = mockMvc.perform(post("/api/v1/requests/{id}/return", issuedReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTE"))
                .andExpect(jsonPath("$.receivedByUserId").value(nullValue()))
                .andExpect(jsonPath("$.isReturnVerified").value(false))
                .andExpect(jsonPath("$.returnIssues", hasSize(1)))
                .andReturn();

        JsonNode returnJson = objectMapper.readTree(returnResult.getResponse().getContentAsString());
        long issueId = returnJson.get("returnIssues").get(0).get("id").asLong();

        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", issuedReq.getId(), issueId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true,\"resolutionNotes\":\"Отремонтировано\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.receivedByUserId").value(admin.getId()))
                .andExpect(jsonPath("$.isReturnVerified").value(true));

        mockMvc.perform(get("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("needsReturnVerification", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem(issuedReq.getId().intValue()))));
    }

    @Test
    void securityMatrixIdorAndUnsafePhotoUrlValidationShouldBeEnforced() throws Exception {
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
        EquipmentModelEntity model = persistModel("HandoverSec " + UUID.randomUUID(), category);
        StorageLocationEntity location = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-H4");
        EquipmentUnitEntity unit1 = persistUnit(
                model, "INV-H4-1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);
        EquipmentUnitEntity unit2 = persistUnit(
                model, "INV-H4-2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, location);

        RequestEntity approvedForEvent1 = persistApprovedRequest(
                ownerStudent, event1, now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.HOURS), unit1);
        RequestEntity issuedForEvent1 = persistRequestWithStatus(
                ownerStudent, event1, now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.HOURS), unit1, RequestStatus.ISSUED);
        issuedForEvent1.setActualIssuedAt(now.minus(30, ChronoUnit.MINUTES));
        issuedForEvent1.setIssuedByUserId(ownerStudent.getId());
        requestRepository.saveAndFlush(issuedForEvent1);

        RequestEntity returnedForEvent1 = persistRequestWithStatus(
                ownerStudent, event1, now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.HOURS), unit1, RequestStatus.RETURNED);
        returnedForEvent1.setActualIssuedAt(now.minus(30, ChronoUnit.MINUTES));
        returnedForEvent1.setActualReturnedAt(now.minus(10, ChronoUnit.MINUTES));
        requestRepository.saveAndFlush(returnedForEvent1);

        RequestEntity reqA = persistRequestWithStatus(
                ownerStudent, event1, now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.HOURS), unit1, RequestStatus.DISPUTE);
        RequestEntity reqB = persistRequestWithStatus(
                otherStudent, event2, now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.HOURS), unit2, RequestStatus.DISPUTE);

        ReturnIssueEntity issueOfReqB = new ReturnIssueEntity();
        issueOfReqB.setRequest(reqB);
        issueOfReqB.setUnit(unit2);
        issueOfReqB.setReportedByUser(otherStudent);
        issueOfReqB.setIssueType(ReturnIssueType.DAMAGE);
        issueOfReqB.setDescription("Чужой инцидент");
        issueOfReqB.setCreatedAt(now);
        issueOfReqB = returnIssueRepository.saveAndFlush(issueOfReqB);

        entityManager.flush();
        entityManager.clear();

        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String ec2Token = jwtService.generateAccessToken(ec2.getId(), ec2.getEmail());
        String ownerToken = jwtService.generateAccessToken(ownerStudent.getId(), ownerStudent.getEmail());
        String otherStudentToken = jwtService.generateAccessToken(otherStudent.getId(), otherStudent.getEmail());

        // Foreign CURATOR and foreign STUDENT on /return -> 403
        mockMvc.perform(post("/api/v1/requests/{id}/return", issuedForEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasIssues\":false}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/return", issuedForEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasIssues\":false}"))
                .andExpect(status().isForbidden());

        // Foreign EVENT_CURATOR (event2) on /pickup and /verify-return of event1 -> 403
        mockMvc.perform(post("/api/v1/requests/{id}/pickup", approvedForEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/verify-return", returnedForEvent1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isComplete\":true}"))
                .andExpect(status().isForbidden());

        // CURATOR on PATCH /issues/{issueId} -> 403
        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", reqB.getId(), issueOfReqB.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true}"))
                .andExpect(status().isForbidden());

        // IDOR: ADMIN tries to resolve reqB's issue under reqA path -> 404
        mockMvc.perform(patch("/api/v1/requests/{id}/issues/{issueId}", reqA.getId(), issueOfReqB.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true}"))
                .andExpect(status().isNotFound());

        // Unsafe photoUrls -> 400
        for (String unsafeUrl : List.of("javascript:alert(1)", "../secret.png")) {
            String unsafeBody = objectMapper.writeValueAsString(Map.of(
                    "hasIssues", true,
                    "issues", List.of(Map.of(
                            "unitId", unit1.getId(),
                            "issueType", "DAMAGE",
                            "description", "Тест XSS",
                            "photoUrls", List.of(unsafeUrl)
                    ))
            ));
            mockMvc.perform(post("/api/v1/requests/{id}/return", issuedForEvent1.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(unsafeBody))
                    .andExpect(status().isBadRequest());
        }
    }

    private UserEntity persistUser(boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("req-ho-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Handover Test " + UUID.randomUUID().toString().substring(0, 6));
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
                "Handover Event " + UUID.randomUUID(),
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

    private RequestEntity persistApprovedRequest(
            UserEntity user,
            EventEntity event,
            Instant startDate,
            Instant endDate,
            EquipmentUnitEntity unit
    ) {
        return persistRequestWithStatus(user, event, startDate, endDate, unit, RequestStatus.APPROVED);
    }

    private RequestEntity persistRequestWithStatus(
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
        req.setPurpose("Тест выдачи/возврата " + UUID.randomUUID());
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
