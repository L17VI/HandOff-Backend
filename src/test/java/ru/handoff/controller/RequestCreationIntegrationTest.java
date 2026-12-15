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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.ReturnIssueEntity;
import ru.handoff.entity.ReturnIssueType;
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
import ru.handoff.repository.NotificationRepository;
import ru.handoff.repository.RequestExtensionRepository;
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.ReturnIssueRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.TaskTypeRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import ru.handoff.service.RequestDetailAssembler;
import ru.handoff.dto.RequestDetailDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RequestCreationIntegrationTest {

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
    private RequestRepository requestRepository;
    @Autowired
    private RequestItemRepository requestItemRepository;
    @Autowired
    private RequestItemUnitRepository requestItemUnitRepository;
    @Autowired
    private RequestExtensionRepository requestExtensionRepository;
    @Autowired
    private ReturnIssueRepository returnIssueRepository;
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
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private RequestDetailAssembler requestDetailAssembler;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String ephemeralSecret = Base64.getEncoder().encodeToString(keyBytes);
        registry.add("app.jwt.secret", () -> ephemeralSecret);
    }

    @Test
    void allSixNewEntitiesShouldPersistAndRoundTripThroughPostgresValidationSchema() {
        UserEntity admin = persistUser(false, true);
        assignRole(admin, RoleCode.ADMIN, null, Instant.now().minus(1, ChronoUnit.HOURS), null);
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("RoundTrip Model " + UUID.randomUUID(), category, false, null, 0, Set.of());
        StorageLocationEntity loc = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        EquipmentUnitEntity unit = persistUnit(model, "INV-RT-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, loc, false);

        RequestEntity request = new RequestEntity();
        request.setUser(student);
        request.setPurpose("Проверка схемы");
        request.setUsageLocation("D412");
        request.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        request.setStartDate(Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        request.setEndDate(Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        request.setStatus(RequestStatus.DISPUTE);
        request = requestRepository.saveAndFlush(request);

        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(request);
        item.setModel(model);
        item.setQuantity(1);
        item = requestItemRepository.saveAndFlush(item);

        RequestItemUnitEntity link = new RequestItemUnitEntity();
        link.setRequestItem(item);
        link.setUnit(unit);
        requestItemUnitRepository.saveAndFlush(link);

        RequestExtensionEntity ext = new RequestExtensionEntity();
        ext.setRequest(request);
        ext.setRequestedByUser(student);
        ext.setOldEndDate(request.getEndDate());
        ext.setNewEndDate(request.getEndDate().plus(1, ChronoUnit.DAYS));
        ext.setReason("Дополнительные замеры");
        ext.setStatus(RequestExtensionStatus.PENDING);
        ext = requestExtensionRepository.saveAndFlush(ext);

        ReturnIssueEntity issue = new ReturnIssueEntity();
        issue.setRequest(request);
        issue.setUnit(unit);
        issue.setReportedByUser(admin);
        issue.setIssueType(ReturnIssueType.DAMAGE);
        issue.setDescription("Повреждён кабель питания");
        issue.setPhotoUrls(List.of("issues/1.jpg", "issues/2.jpg"));
        issue.setResolved(false);
        issue = returnIssueRepository.saveAndFlush(issue);

        NotificationEntity notification = new NotificationEntity();
        notification.setUser(admin);
        notification.setRequest(request);
        notification.setNotificationType(NotificationType.NEW_REQUEST);
        notification.setTitle("Новая заявка");
        notification.setMessage("Тестовое уведомление");
        notification = notificationRepository.saveAndFlush(notification);

        entityManager.flush();
        entityManager.clear();

        RequestEntity reloaded = requestRepository.findWithDetailsById(request.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(RequestStatus.DISPUTE);
        List<ReturnIssueEntity> issues = returnIssueRepository.findByRequestIdInOrderByIdAsc(List.of(request.getId()));
        assertThat(issues).hasSize(1);
        assertThat(issues.getFirst().getPhotoUrls()).containsExactly("issues/1.jpg", "issues/2.jpg");
        assertThat(requestExtensionRepository.findByRequestIdInOrderByIdAsc(List.of(request.getId())))
                .hasSize(1);
        assertThat(notificationRepository.findById(notification.getId())).isPresent();

        RequestDetailDto assembled = requestDetailAssembler.assembleAll(List.of(reloaded)).getFirst();
        assertThat(assembled.status()).isEqualTo(RequestStatus.DISPUTE);
        assertThat(assembled.items()).hasSize(1);
        assertThat(assembled.items().getFirst().assignedUnits()).hasSize(1);
        assertThat(assembled.items().getFirst().assignedUnits().getFirst().storageLocation().boxNumber())
                .isEqualTo("Коробка 1");
        assertThat(assembled.extensions()).hasSize(1);
        assertThat(assembled.returnIssues()).hasSize(1);
        assertThat(assembled.returnIssues().getFirst().photoUrls())
                .containsExactly("issues/1.jpg", "issues/2.jpg");
    }

    @Test
    void securityMatrixAndSpoofingProtectionShouldEnforceRolesAndIgnoreClientForgedFields() throws Exception {
        UserEntity admin = persistUser(false, true);
        assignRole(admin, RoleCode.ADMIN, null, Instant.now().minus(1, ChronoUnit.HOURS), null);
        UserEntity curator = persistUser(false, true);
        assignRole(curator, RoleCode.CURATOR, null, Instant.now().minus(1, ChronoUnit.HOURS), null);
        Long eventId = insertTestEvent(admin.getId());
        UserEntity eventCuratorOnly = persistUser(false, true);
        assignRole(eventCuratorOnly, RoleCode.EVENT_CURATOR, eventId,
                Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(5, ChronoUnit.DAYS));
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("Sec Model " + UUID.randomUUID(), category, false, null, 0, Set.of());
        StorageLocationEntity loc = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        persistUnit(model, "INV-SEC-1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, loc, false);
        persistUnit(model, "INV-SEC-2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, loc, false);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());
        String eventCuratorToken = jwtService.generateAccessToken(eventCuratorOnly.getId(), eventCuratorOnly.getEmail());

        String dateStr = LocalDate.now(ZoneOffset.UTC).plusDays(7).toString();

        // Spoofed fields userId, isTrusted, status, reviewedByUserId must be ignored
        Map<String, Object> spoofedPayload = new LinkedHashMap<>();
        spoofedPayload.put("userId", admin.getId());
        spoofedPayload.put("isTrusted", true);
        spoofedPayload.put("status", "APPROVED");
        spoofedPayload.put("reviewedByUserId", admin.getId());
        spoofedPayload.put("purpose", "Попытка подмены");
        spoofedPayload.put("usageLocation", "D412");
        spoofedPayload.put("usageLocationType", "UNIVERSITY_BUILDING");
        spoofedPayload.put("startDate", dateStr);
        spoofedPayload.put("endDate", dateStr);
        spoofedPayload.put("items", List.of(Map.of("modelId", model.getId(), "quantity", 1)));
        String json = objectMapper.writeValueAsString(spoofedPayload);

        // 1. Anonymous -> 401
        mockMvc.perform(post("/api/v1/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // 2. EVENT_CURATOR only -> 403
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + eventCuratorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // 3. STUDENT -> 201, owner is student (not spoofed admin), status=PENDING, isTrusted=false
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.id").value(student.getId()))
                .andExpect(jsonPath("$.user.isTrusted").value(false))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.reviewedByUserId").value(nullValue()));

        // 4. CURATOR and ADMIN -> 201
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.id").value(curator.getId()));

        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.id").value(admin.getId()));
    }

    @Test
    void regularStudentPendingCreationShouldTrackInQueueHideBoxNumberAndNotifyOnlyEligibleRecipients()
            throws Exception {
        Instant now = Instant.now();
        UserEntity activeAdmin = persistUser(false, true);
        assignRole(activeAdmin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity activeCurator = persistUser(false, true);
        assignRole(activeCurator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);

        // User holding BOTH ADMIN and CURATOR -> must receive exactly 1 notification
        UserEntity dualRoleAdminCurator = persistUser(false, true);
        assignRole(dualRoleAdminCurator, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);
        assignRole(dualRoleAdminCurator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);

        Long targetEventId = insertTestEvent(activeAdmin.getId());
        Long otherEventId = insertTestEvent(activeAdmin.getId());

        UserEntity activeEventCurator = persistUser(false, true);
        assignRole(activeEventCurator, RoleCode.EVENT_CURATOR, targetEventId,
                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));

        // Must NOT be notified:
        UserEntity inactiveAdmin = persistUser(false, false);
        assignRole(inactiveAdmin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);

        UserEntity expiredEventCurator = persistUser(false, true);
        assignRole(expiredEventCurator, RoleCode.EVENT_CURATOR, targetEventId,
                now.minus(5, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS));

        UserEntity futureEventCurator = persistUser(false, true);
        assignRole(futureEventCurator, RoleCode.EVENT_CURATOR, targetEventId,
                now.plus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));

        UserEntity otherEventCurator = persistUser(false, true);
        assignRole(otherEventCurator, RoleCode.EVENT_CURATOR, otherEventId,
                now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));

        UserEntity student1 = persistUser(false, true);
        assignRole(student1, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity student2 = persistUser(false, true);
        assignRole(student2, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        TaskTypeEntity exhibition = taskTypeRepository.findAllByOrderByIdAsc().stream()
                .filter(t -> "EXHIBITION".equals(t.getCode()))
                .findFirst()
                .orElseThrow();

        EquipmentModelEntity model = persistModel("Pending Model " + UUID.randomUUID(), category, false, null, 0, Set.of(exhibition));
        StorageLocationEntity loc = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Секретная-Коробка-99");
        persistUnit(model, "INV-PND-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, loc, false);

        entityManager.flush();
        entityManager.clear();

        String student1Token = jwtService.generateAccessToken(student1.getId(), student1.getEmail());
        String student2Token = jwtService.generateAccessToken(student2.getId(), student2.getEmail());
        String dateStr = LocalDate.now(ZoneOffset.UTC).plusDays(7).toString();

        Map<String, Object> body = Map.of(
                "eventId", targetEventId,
                "taskTypeId", exhibition.getId(),
                "purpose", "Подготовка стенда",
                "usageLocation", "Аудитория D412",
                "usageBuilding", "Корпус D",
                "usageLocationType", "UNIVERSITY_BUILDING",
                "startDate", dateStr,
                "endDate", dateStr,
                "items", List.of(Map.of("modelId", model.getId(), "quantity", 1))
        );

        MvcResult firstResult = mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + student1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.inQueue").value(false))
                .andExpect(jsonPath("$.requiresOwnerApproval").value(false))
                .andExpect(jsonPath("$.isReturnVerified").value(false))
                .andExpect(jsonPath("$.returnVerified").doesNotExist())
                .andExpect(jsonPath("$.user.isTrusted").value(false))
                .andExpect(jsonPath("$.event.id").value(targetEventId))
                .andExpect(jsonPath("$.taskType.id").value(exhibition.getId()))
                .andExpect(jsonPath("$.startDate").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.endDate").value(matchesPattern(ISO_UTC_REGEX)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(0)))
                .andExpect(jsonPath("$.extensions", hasSize(0)))
                .andExpect(jsonPath("$.returnIssues", hasSize(0)))
                .andReturn();

        String firstResponseJson = firstResult.getResponse().getContentAsString();
        assertThat(firstResponseJson).doesNotContain("boxNumber", "Секретная-Коробка-99");
        long firstRequestId = objectMapper.readTree(firstResponseJson).get("id").asLong();

        entityManager.flush();
        entityManager.clear();

        // Verify DB persistence & recipients of NEW_REQUEST notifications
        RequestEntity persistedReq = requestRepository.findById(firstRequestId).orElseThrow();
        assertThat(persistedReq.getStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(requestItemUnitRepository.findByRequestItemIdInOrderByIdAsc(
                requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(firstRequestId))
                        .stream().map(RequestItemEntity::getId).toList()
        )).isEmpty();

        List<NotificationEntity> notifications = notificationRepository.findByRequestIdOrderByIdAsc(firstRequestId);
        List<Long> notifiedUserIds = notifications.stream().map(n -> n.getUser().getId()).toList();
        assertThat(notifiedUserIds).contains(
                activeAdmin.getId(),
                activeCurator.getId(),
                dualRoleAdminCurator.getId(),
                activeEventCurator.getId()
        );
        assertThat(notifiedUserIds).doesNotContain(
                inactiveAdmin.getId(),
                expiredEventCurator.getId(),
                futureEventCurator.getId(),
                otherEventCurator.getId(),
                student1.getId(),
                student2.getId()
        );
        assertThat(notifiedUserIds.stream().filter(id -> id.equals(dualRoleAdminCurator.getId())).count())
                .isEqualTo(1L);
        assertThat(notifications).allSatisfy(n -> {
            assertThat(n.getNotificationType()).isEqualTo(NotificationType.NEW_REQUEST);
            assertThat(n.isRead()).isFalse();
            assertThat(n.getReadAt()).isNull();
        });

        // Second overlapping request (without eventId) -> inQueue=true and notifies only global ADMIN/CURATOR (not EVENT_CURATOR)
        Map<String, Object> secondBody = Map.of(
                "taskTypeId", exhibition.getId(),
                "purpose", "Подготовка стенда (без мероприятия)",
                "usageLocation", "Аудитория D412",
                "usageBuilding", "Корпус D",
                "usageLocationType", "UNIVERSITY_BUILDING",
                "startDate", dateStr,
                "endDate", dateStr,
                "items", List.of(Map.of("modelId", model.getId(), "quantity", 1))
        );
        MvcResult secondResult = mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + student2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(secondBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.inQueue").value(true))
                .andExpect(jsonPath("$.event").value(nullValue()))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(0)))
                .andReturn();

        long secondRequestId = objectMapper.readTree(secondResult.getResponse().getContentAsString()).get("id").asLong();
        List<Long> secondNotifiedUserIds = notificationRepository.findByRequestIdOrderByIdAsc(secondRequestId).stream()
                .map(n -> n.getUser().getId())
                .toList();
        assertThat(secondNotifiedUserIds).contains(activeAdmin.getId(), activeCurator.getId(), dualRoleAdminCurator.getId());
        assertThat(secondNotifiedUserIds).doesNotContain(activeEventCurator.getId(), inactiveAdmin.getId());

        entityManager.flush();
        entityManager.clear();
        List<RequestDetailDto> batchAssembled = requestDetailAssembler.assembleAll(List.of(
                requestRepository.findWithDetailsById(firstRequestId).orElseThrow(),
                requestRepository.findWithDetailsById(secondRequestId).orElseThrow()
        ));
        assertThat(batchAssembled).hasSize(2);
        assertThat(batchAssembled).allSatisfy(dto -> {
            assertThat(dto.inQueue()).isTrue();
            assertThat(dto.items().getFirst().assignedUnits()).isEmpty();
        });
    }

    @Test
    void trustedStudentShouldAutoApprovePrioritizeAuditoriumAndDecreaseCatalogAvailability() throws Exception {
        UserEntity trustedStudent = persistUser(true, true);
        assignRole(trustedStudent, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("Trusted Model " + UUID.randomUUID(), category, false, null, 0, Set.of());

        StorageLocationEntity adminHomeLoc = persistLocation(StorageLocationType.ADMIN_HOME, null, "Дом администратора", null, "Коробка-Дом");
        StorageLocationEntity audLoc = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж B", "Коробка №4");

        // Persist ADMIN_HOME UNIVERSITY unit with lower ID and AUDITORIUM UNIVERSITY unit with higher ID
        EquipmentUnitEntity homeUniUnit = persistUnit(model, "INV-TR-HOME-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, adminHomeLoc, false);
        EquipmentUnitEntity audUniUnit = persistUnit(model, "INV-TR-AUD-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, audLoc, false);

        entityManager.flush();
        entityManager.clear();

        String trustedToken = jwtService.generateAccessToken(trustedStudent.getId(), trustedStudent.getEmail());
        String dateStr = LocalDate.now(ZoneOffset.UTC).plusDays(7).toString();

        // Before booking: catalog shows 2 available units
        mockMvc.perform(get("/api/v1/equipment-models/{id}", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .param("startDate", dateStr)
                        .param("endDate", dateStr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableUnitsCount").value(2));

        // Trusted student books qty=1 -> auto-approved, picks AUDITORIUM unit over ADMIN_HOME unit
        MvcResult approvedResult = mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "purpose", "Доверенная бронь",
                                "usageLocation", "D412",
                                "usageBuilding", "Корпус D",
                                "usageLocationType", "UNIVERSITY_BUILDING",
                                "startDate", dateStr,
                                "endDate", dateStr,
                                "items", List.of(Map.of("modelId", model.getId(), "quantity", 1))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.user.isTrusted").value(true))
                .andExpect(jsonPath("$.inQueue").value(false))
                .andExpect(jsonPath("$.requiresOwnerApproval").value(false))
                .andExpect(jsonPath("$.reviewedByUserId").value(nullValue()))
                .andExpect(jsonPath("$.reviewedAt").value(nullValue()))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(1)))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].unitId").value(audUniUnit.getId()))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value("Коробка №4"))
                .andReturn();

        long approvedReqId = objectMapper.readTree(approvedResult.getResponse().getContentAsString()).get("id").asLong();
        assertThat(notificationRepository.findByRequestIdOrderByIdAsc(approvedReqId)).isEmpty();

        entityManager.flush();
        entityManager.clear();

        // After booking: catalog shows 1 available unit (2 - 1 = 1), homeUniUnit remains free
        mockMvc.perform(get("/api/v1/equipment-models/{id}", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .param("startDate", dateStr)
                        .param("endDate", dateStr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableUnitsCount").value(1));

        assertThat(homeUniUnit.getId()).isNotEqualTo(audUniUnit.getId());
    }

    @Test
    void businessRules422AndTrustedFallbackToPendingShouldWorkEndToEnd() throws Exception {
        UserEntity trusted = persistUser(true, true);
        assignRole(trusted, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);
        UserEntity regular = persistUser(false, true);
        assignRole(regular, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        List<TaskTypeEntity> taskTypes = taskTypeRepository.findAllByOrderByIdAsc();
        TaskTypeEntity exhibition = taskTypes.stream().filter(t -> "EXHIBITION".equals(t.getCode())).findFirst().orElseThrow();
        TaskTypeEntity defense = taskTypes.stream().filter(t -> "DEFENSE".equals(t.getCode())).findFirst().orElseThrow();

        StorageLocationEntity audLoc = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка 1");
        StorageLocationEntity homeLoc = persistLocation(StorageLocationType.ADMIN_HOME, null, "Дом админа", null, "Ящик-Дом");
        StorageLocationEntity extLoc = persistLocation(StorageLocationType.EXTERNAL_VENUE, null, "Артэтаж", "Склад", null);

        // 1. External-only model
        EquipmentModelEntity externalModel = persistModel("External " + UUID.randomUUID(), category, false, null, 0, Set.of());
        persistUnit(externalModel, "INV-EXT-" + UUID.randomUUID(), OwnerInfo.EXTERNAL, false, ConditionStatus.WORKING, extLoc, false);

        // 2. Blocked model
        EquipmentModelEntity blockedModel = persistModel("Blocked " + UUID.randomUUID(), category, true, null, 0, Set.of());
        persistUnit(blockedModel, "INV-BLK-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, audLoc, false);

        // 3. PERSONAL_ADMIN in ADMIN_HOME model (requires 24h advance, cannot auto-approve for trusted)
        EquipmentModelEntity personalAdminModel = persistModel("PersonalAdmin " + UUID.randomUUID(), category, false, null, 0, Set.of());
        persistUnit(personalAdminModel, "INV-PA-" + UUID.randomUUID(), OwnerInfo.PERSONAL_ADMIN, false, ConditionStatus.WORKING, homeLoc, false);

        // 4. University pass model (requires 5 days = 120h when outside UNIVERSITY_BUILDING) & restricted taskType
        EquipmentModelEntity passModel = persistModel("PassProjector " + UUID.randomUUID(), category, false, 7, 0, Set.of(exhibition));
        persistUnit(passModel, "INV-PASS-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, true, ConditionStatus.WORKING, audLoc, false);

        entityManager.flush();
        entityManager.clear();

        String trustedToken = jwtService.generateAccessToken(trusted.getId(), trusted.getEmail());
        String regularToken = jwtService.generateAccessToken(regular.getId(), regular.getEmail());

        Instant futureStart7d = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant futureEnd7d = futureStart7d.plus(4, ChronoUnit.HOURS);

        // 422: External model
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + regularToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, null, UsageLocationType.UNIVERSITY_BUILDING,
                                futureStart7d, futureEnd7d, externalModel.getId(), 1)))
                .andExpect(status().is(422));

        // 422: Blocked model
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + regularToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, null, UsageLocationType.UNIVERSITY_BUILDING,
                                futureStart7d, futureEnd7d, blockedModel.getId(), 1)))
                .andExpect(status().is(422));

        // 422: ADMIN_HOME / PERSONAL_ADMIN with < 24h notice (10h)
        Instant soon10h = Instant.now().plus(10, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, null, UsageLocationType.UNIVERSITY_BUILDING,
                                soon10h, soon10h.plus(2, ChronoUnit.HOURS), personalAdminModel.getId(), 1)))
                .andExpect(status().is(422));

        // 201 PENDING (trusted user falls back to PENDING because only PERSONAL_ADMIN unit is free)
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + trustedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, null, UsageLocationType.UNIVERSITY_BUILDING,
                                futureStart7d, futureEnd7d, personalAdminModel.getId(), 1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.requiresOwnerApproval").value(true))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(0)));

        // 422: requiresUniversityPass taken to EXTERNAL_VENUE with < 5 days (4 days)
        Instant fourDays = Instant.now().plus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + regularToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, exhibition.getId(), UsageLocationType.EXTERNAL_VENUE,
                                fourDays, fourDays.plus(4, ChronoUnit.HOURS), passModel.getId(), 1)))
                .andExpect(status().is(422));

        // 422: disallowed taskTypeId (DEFENSE instead of EXHIBITION)
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + regularToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, defense.getId(), UsageLocationType.UNIVERSITY_BUILDING,
                                futureStart7d, futureEnd7d, passModel.getId(), 1)))
                .andExpect(status().is(422));

        // 422: exceeding maxBookingDaysOverride (7 days -> request 8 days)
        mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + regularToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(null, exhibition.getId(), UsageLocationType.UNIVERSITY_BUILDING,
                                futureStart7d, futureStart7d.plus(8, ChronoUnit.DAYS), passModel.getId(), 1)))
                .andExpect(status().is(422));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentTrustedRequestsForLastUnitShouldPreventDoubleBookingUnderPostgresLocking() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        List<Long> createdUserIds = new ArrayList<>();
        List<Long> createdModelIds = new ArrayList<>();
        List<Long> createdLocationIds = new ArrayList<>();

        try {
            Long[] setupIds = transactionTemplate.execute(status -> {
                UserEntity trusted1 = persistUser(true, true);
                assignRole(trusted1, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);
                UserEntity trusted2 = persistUser(true, true);
                assignRole(trusted2, RoleCode.STUDENT, null, Instant.now().minus(1, ChronoUnit.HOURS), null);

                EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
                EquipmentModelEntity model = persistModel("Race Model " + tag, category, false, null, 0, Set.of());
                StorageLocationEntity loc = persistLocation(StorageLocationType.AUDITORIUM, "Корпус D", "D734", "Стеллаж A", "Коробка Race-" + tag);
                EquipmentUnitEntity lastUnit = persistUnit(model, "INV-RACE-" + tag, OwnerInfo.UNIVERSITY, false, ConditionStatus.WORKING, loc, false);

                return new Long[]{trusted1.getId(), trusted2.getId(), model.getId(), loc.getId(), lastUnit.getId()};
            });

            assertThat(setupIds).isNotNull();
            Long user1Id = setupIds[0];
            Long user2Id = setupIds[1];
            Long modelId = setupIds[2];
            Long locId = setupIds[3];
            Long unitId = setupIds[4];

            createdUserIds.add(user1Id);
            createdUserIds.add(user2Id);
            createdModelIds.add(modelId);
            createdLocationIds.add(locId);

            UserEntity user1 = userRepository.findById(user1Id).orElseThrow();
            UserEntity user2 = userRepository.findById(user2Id).orElseThrow();
            String token1 = jwtService.generateAccessToken(user1.getId(), user1.getEmail());
            String token2 = jwtService.generateAccessToken(user2.getId(), user2.getEmail());

            Instant start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
            Instant end = start.plus(4, ChronoUnit.HOURS);
            String payload = requestJson(null, null, UsageLocationType.UNIVERSITY_BUILDING, start, end, modelId, 1);

            CountDownLatch readyLatch = new CountDownLatch(2);
            CountDownLatch startLatch = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<JsonNode> f1 = pool.submit(() -> performConcurrentCreate(token1, payload, readyLatch, startLatch));
                Future<JsonNode> f2 = pool.submit(() -> performConcurrentCreate(token2, payload, readyLatch, startLatch));

                assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
                startLatch.countDown();

                JsonNode res1 = f1.get(15, TimeUnit.SECONDS);
                JsonNode res2 = f2.get(15, TimeUnit.SECONDS);

                List<String> statuses = List.of(
                        res1.get("status").asString(),
                        res2.get("status").asString()
                );
                assertThat(statuses).containsExactlyInAnyOrder("APPROVED", "PENDING");

                JsonNode approvedRes = "APPROVED".equals(res1.get("status").asString()) ? res1 : res2;
                JsonNode pendingRes = "PENDING".equals(res1.get("status").asString()) ? res1 : res2;

                assertThat(approvedRes.get("items").get(0).get("assignedUnits")).hasSize(1);
                assertThat(pendingRes.get("items").get(0).get("assignedUnits")).isEmpty();
                assertThat(pendingRes.get("inQueue").asBoolean()).isTrue();

                Integer reservedCount = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM request_item_units WHERE unit_id = ?",
                        Integer.class,
                        unitId
                );
                assertThat(reservedCount).isEqualTo(1);
            } finally {
                pool.shutdownNow();
            }
        } finally {
            // Mandatory cleanup of committed records created during the concurrency test.
            transactionTemplate.executeWithoutResult(status -> {
                for (Long modelId : createdModelIds) {
                    jdbcTemplate.update(
                            """
                            DELETE FROM notifications
                            WHERE request_id IN (SELECT request_id FROM request_items WHERE model_id = ?)
                            """,
                            modelId
                    );
                    jdbcTemplate.update(
                            """
                            DELETE FROM requests
                            WHERE id IN (SELECT request_id FROM request_items WHERE model_id = ?)
                            """,
                            modelId
                    );
                    jdbcTemplate.update("DELETE FROM equipment_units WHERE model_id = ?", modelId);
                    jdbcTemplate.update("DELETE FROM equipment_models WHERE id = ?", modelId);
                }
                for (Long locId : createdLocationIds) {
                    jdbcTemplate.update("DELETE FROM storage_locations WHERE id = ?", locId);
                }
                for (Long userId : createdUserIds) {
                    jdbcTemplate.update("DELETE FROM notifications WHERE user_id = ?", userId);
                    jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                    jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
                }
            });
        }
    }

    private JsonNode performConcurrentCreate(
            String token,
            String payload,
            CountDownLatch readyLatch,
            CountDownLatch startLatch
    ) throws Exception {
        readyLatch.countDown();
        if (!startLatch.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start concurrent requests");
        }
        MvcResult result = mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String requestJson(
            Long eventId,
            Long taskTypeId,
            UsageLocationType locationType,
            Instant start,
            Instant end,
            Long modelId,
            int quantity
    ) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (eventId != null) {
            body.put("eventId", eventId);
        }
        if (taskTypeId != null) {
            body.put("taskTypeId", taskTypeId);
        }
        body.put("purpose", "Интеграционный тест заявки");
        body.put("usageLocation", "Тестовая локация");
        body.put("usageBuilding", "Корпус D");
        body.put("usageLocationType", locationType.name());
        body.put("startDate", start.toString());
        body.put("endDate", end.toString());
        body.put("items", List.of(Map.of("modelId", modelId, "quantity", quantity)));
        return objectMapper.writeValueAsString(body);
    }

    private UserEntity persistUser(boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("req-test-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Test User " + UUID.randomUUID().toString().substring(0, 6));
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

    private Long insertTestEvent(Long createdByUserId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO events (title, event_type, venue, start_date, end_date, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                "Req Test Event " + UUID.randomUUID(),
                "INTERNAL",
                "Корпус D",
                Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(10, ChronoUnit.DAYS)),
                createdByUserId
        );
    }

    private EquipmentModelEntity persistModel(
            String name,
            EquipmentCategoryEntity category,
            boolean blocked,
            Integer maxDays,
            Integer minHours,
            Set<TaskTypeEntity> allowedTaskTypes
    ) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName(name);
        model.setCategory(category);
        model.setBookingBlocked(blocked);
        model.setBlockReason(blocked ? "Причина блокировки" : null);
        model.setMaxBookingDaysOverride(maxDays);
        model.setMinAdvanceHoursOverride(minHours);
        model.getAllowedTaskTypes().addAll(allowedTaskTypes);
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
            boolean bookingBlocked
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber(inventoryNumber);
        unit.setOwnerInfo(ownerInfo);
        unit.setRequiresUniversityPass(requiresUniversityPass);
        unit.setConditionStatus(conditionStatus);
        unit.setStorageLocation(storageLocation);
        unit.setBookingBlocked(bookingBlocked);
        unit.setBlockReason(bookingBlocked ? "Blocked for test" : null);
        return equipmentUnitRepository.saveAndFlush(unit);
    }
}
