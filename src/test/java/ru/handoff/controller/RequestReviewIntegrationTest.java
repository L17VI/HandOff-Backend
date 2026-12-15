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
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.NotificationEntity;
import ru.handoff.entity.NotificationType;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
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
import ru.handoff.repository.RequestItemRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RequestReviewIntegrationTest {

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

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @Test
    void reviewAccessMatrixAndPersonalAdminRestrictionShouldWorkEndToEnd() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity admin = persistUser(true, true);
        assignRole(admin, RoleCode.ADMIN, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        EventEntity event1 = persistEvent(admin.getId(), now);
        EventEntity event2 = persistEvent(admin.getId(), now);

        UserEntity ec1 = persistUser(false, true);
        assignRole(ec1, RoleCode.EVENT_CURATOR, event1.getId(), now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));
        UserEntity ec2 = persistUser(false, true);
        assignRole(ec2, RoleCode.EVENT_CURATOR, event2.getId(), now.minus(1, ChronoUnit.HOURS), now.plus(5, ChronoUnit.DAYS));
        UserEntity student = persistUser(false, true);
        assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity uniModel = persistModel("ReviewUni " + UUID.randomUUID(), category);
        EquipmentModelEntity personalModel = persistModel("ReviewPersonal " + UUID.randomUUID(), category);

        StorageLocationEntity audLoc = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-Ревью");
        StorageLocationEntity homeLoc = persistLocation(StorageLocationType.ADMIN_HOME, "Дом-Коробка");
        persistUnit(uniModel, "INV-REV-U-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc);
        persistUnit(personalModel, "INV-REV-P-" + UUID.randomUUID(), OwnerInfo.PERSONAL_ADMIN, ConditionStatus.WORKING, homeLoc);

        Instant start = now.plus(7, ChronoUnit.DAYS);
        Instant end = start.plus(4, ChronoUnit.HOURS);

        RequestEntity event1Req = persistPendingRequest(student, event1, start, end, uniModel, 1);
        RequestEntity noEventReq = persistPendingRequest(student, null, start, end, uniModel, 1);
        RequestEntity personalReq = persistPendingRequest(student, null, start, end, personalModel, 1);

        entityManager.flush();
        entityManager.clear();

        String studentToken = jwtService.generateAccessToken(student.getId(), student.getEmail());
        String ec1Token = jwtService.generateAccessToken(ec1.getId(), ec1.getEmail());
        String ec2Token = jwtService.generateAccessToken(ec2.getId(), ec2.getEmail());
        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String adminToken = jwtService.generateAccessToken(admin.getId(), admin.getEmail());

        // STUDENT -> 403; wrong-event EVENT_CURATOR -> 403; no-event EVENT_CURATOR -> 403
        mockMvc.perform(post("/api/v1/requests/{id}/approve", event1Req.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/reject", event1Req.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Нет\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/requests/{id}/approve", event1Req.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/approve", noEventReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/requests/{id}/reject", noEventReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Нет\"}"))
                .andExpect(status().isForbidden());

        // Assigned EVENT_CURATOR approves event1Req -> 200
        mockMvc.perform(post("/api/v1/requests/{id}/approve", event1Req.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ec1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reviewedByUserId").value(ec1.getId()))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value("Коробка-Ревью"));

        // PERSONAL_ADMIN: CURATOR -> 409, ADMIN -> 200
        mockMvc.perform(post("/api/v1/requests/{id}/approve", personalReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/requests/{id}/approve", personalReq.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.requiresOwnerApproval").value(true))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value("Дом-Коробка"));
    }

    @Test
    void approveCompetitionShouldAutoRejectOnlyInsufficientPendingAndValidateManualConflicts() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        UserEntity curator = persistUser(true, true);
        assignRole(curator, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity s1 = persistUser(false, true);
        assignRole(s1, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity s2 = persistUser(false, true);
        assignRole(s2, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);
        UserEntity s3 = persistUser(false, true);
        assignRole(s3, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("CompeteModel " + UUID.randomUUID(), category);
        StorageLocationEntity audLoc = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-Конкуренция");

        EquipmentUnitEntity unit1 = persistUnit(model, "INV-CMP-1-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc);
        EquipmentUnitEntity unit2 = persistUnit(model, "INV-CMP-2-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, audLoc);
        EquipmentUnitEntity defectiveUnit = persistUnit(model, "INV-CMP-DEF-" + UUID.randomUUID(), OwnerInfo.UNIVERSITY, ConditionStatus.DEFECTIVE, audLoc);

        Instant start = now.plus(7, ChronoUnit.DAYS);
        Instant end = start.plus(4, ChronoUnit.HOURS);

        // 3 overlapping PENDING requests for model with 2 working units: R1 (qty=1), R2 (qty=2), R3 (qty=1)
        RequestEntity r1 = persistPendingRequest(s1, null, start, end, model, 1);
        RequestEntity r2 = persistPendingRequest(s2, null, start, end, model, 2);
        RequestEntity r3 = persistPendingRequest(s3, null, start, end, model, 1);

        RequestItemEntity r1Item = requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(r1.getId())).getFirst();

        entityManager.flush();
        entityManager.clear();

        String curatorToken = jwtService.generateAccessToken(curator.getId(), curator.getEmail());
        String s1Token = jwtService.generateAccessToken(s1.getId(), s1.getEmail());

        // Manual approve with DEFECTIVE unit -> 409
        mockMvc.perform(post("/api/v1/requests/{id}/approve", r1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "unitAssignments", List.of(Map.of(
                                        "requestItemId", r1Item.getId(),
                                        "unitIds", List.of(defectiveUnit.getId())))))))
                .andExpect(status().isConflict());

        // Auto-approve R1 (qty=1) -> picks unit1, R2 (qty=2) auto-rejected, R3 (qty=1) stays PENDING
        mockMvc.perform(post("/api/v1/requests/{id}/approve", r1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(1)))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].unitId").value(unit1.getId()));

        entityManager.flush();
        entityManager.clear();

        // GET /requests/{id} for R1 reveals assignedUnits + boxNumber
        mockMvc.perform(get("/api/v1/requests/{id}", r1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + s1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value("Коробка-Конкуренция"));

        // Verify R2 rejected with exact system reason & R3 still PENDING
        RequestEntity reloadedR2 = requestRepository.findById(r2.getId()).orElseThrow();
        assertThat(reloadedR2.getStatus()).isEqualTo(RequestStatus.REJECTED);
        assertThat(reloadedR2.getRejectionReason()).isEqualTo("Оборудование зарезервировано по другой заявке");
        assertThat(reloadedR2.getReviewedByUserId()).isNull();
        assertThat(reloadedR2.getReviewedAt()).isNotNull();

        RequestEntity reloadedR3 = requestRepository.findById(r3.getId()).orElseThrow();
        assertThat(reloadedR3.getStatus()).isEqualTo(RequestStatus.PENDING);

        // Verify notifications in DB
        List<NotificationEntity> r1Notifs = notificationRepository.findByRequestIdOrderByIdAsc(r1.getId());
        assertThat(r1Notifs).hasSize(1);
        assertThat(r1Notifs.getFirst().getNotificationType()).isEqualTo(NotificationType.REQUEST_APPROVED);
        assertThat(r1Notifs.getFirst().getUser().getId()).isEqualTo(s1.getId());

        List<NotificationEntity> r2Notifs = notificationRepository.findByRequestIdOrderByIdAsc(r2.getId());
        assertThat(r2Notifs).hasSize(1);
        assertThat(r2Notifs.getFirst().getNotificationType()).isEqualTo(NotificationType.REQUEST_REJECTED);
        assertThat(r2Notifs.getFirst().getMessage()).contains("Оборудование зарезервировано по другой заявке");

        assertThat(notificationRepository.findByRequestIdOrderByIdAsc(r3.getId())).isEmpty();

        // Repeat /approve and /reject on already APPROVED R1 -> 409
        mockMvc.perform(post("/api/v1/requests/{id}/approve", r1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/requests/{id}/reject", r1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Поздно\"}"))
                .andExpect(status().isConflict());

        // Manual /approve on R3 attempting to assign already-reserved unit1 -> 409
        RequestItemEntity r3Item = requestItemRepository.findByRequestIdInOrderByIdAsc(List.of(r3.getId())).getFirst();
        mockMvc.perform(post("/api/v1/requests/{id}/approve", r3.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "unitAssignments", List.of(Map.of(
                                        "requestItemId", r3Item.getId(),
                                        "unitIds", List.of(unit1.getId())))))))
                .andExpect(status().isConflict());

        // Explicit /reject on R3 -> 200 + notification
        mockMvc.perform(post("/api/v1/requests/{id}/reject", r3.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Отменено вручную\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("Отменено вручную"))
                .andExpect(jsonPath("$.reviewedByUserId").value(curator.getId()));

        // Repeat /reject on already REJECTED R3 -> 409
        mockMvc.perform(post("/api/v1/requests/{id}/reject", r3.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + curatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Повторно\"}"))
                .andExpect(status().isConflict());

        assertThat(unit2.getId()).isNotNull();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentApproveCallsOnSameRequestShouldSerializeAndReserveOnlyOnce() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long[] ids = transactionTemplate.execute(status -> {
            Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            UserEntity curator1 = persistUser(true, true);
            assignRole(curator1, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
            UserEntity curator2 = persistUser(true, true);
            assignRole(curator2, RoleCode.CURATOR, null, now.minus(1, ChronoUnit.DAYS), null);
            UserEntity student = persistUser(false, true);
            assignRole(student, RoleCode.STUDENT, null, now.minus(1, ChronoUnit.DAYS), null);

            EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
            EquipmentModelEntity model = persistModel("RaceApprove " + tag, category);
            StorageLocationEntity loc = persistLocation(StorageLocationType.AUDITORIUM, "Коробка-Гонка-" + tag);
            EquipmentUnitEntity unit = persistUnit(model, "INV-RAPR-" + tag, OwnerInfo.UNIVERSITY, ConditionStatus.WORKING, loc);

            Instant start = now.plus(7, ChronoUnit.DAYS);
            Instant end = start.plus(4, ChronoUnit.HOURS);
            RequestEntity pending = persistPendingRequest(student, null, start, end, model, 1);

            return new Long[]{curator1.getId(), curator2.getId(), student.getId(), model.getId(), loc.getId(), unit.getId(), pending.getId()};
        });
        assertThat(ids).isNotNull();

        Long curator1Id = ids[0];
        Long curator2Id = ids[1];
        Long studentId = ids[2];
        Long modelId = ids[3];
        Long locId = ids[4];
        Long unitId = ids[5];
        Long requestId = ids[6];

        try {
            UserEntity c1 = userRepository.findById(curator1Id).orElseThrow();
            UserEntity c2 = userRepository.findById(curator2Id).orElseThrow();
            String token1 = jwtService.generateAccessToken(c1.getId(), c1.getEmail());
            String token2 = jwtService.generateAccessToken(c2.getId(), c2.getEmail());

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> f1 = pool.submit(() -> performApprove(requestId, token1, ready, start));
                Future<Integer> f2 = pool.submit(() -> performApprove(requestId, token2, ready, start));

                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                int s1 = f1.get(15, TimeUnit.SECONDS);
                int s2 = f2.get(15, TimeUnit.SECONDS);
                assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409);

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
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.update("DELETE FROM notifications WHERE request_id = ?", requestId);
                jdbcTemplate.update("DELETE FROM requests WHERE id = ?", requestId);
                jdbcTemplate.update("DELETE FROM equipment_units WHERE model_id = ?", modelId);
                jdbcTemplate.update("DELETE FROM equipment_models WHERE id = ?", modelId);
                jdbcTemplate.update("DELETE FROM storage_locations WHERE id = ?", locId);
                for (Long uid : List.of(curator1Id, curator2Id, studentId)) {
                    jdbcTemplate.update("DELETE FROM notifications WHERE user_id = ?", uid);
                    jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", uid);
                    jdbcTemplate.update("DELETE FROM users WHERE id = ?", uid);
                }
            });
        }
    }

    private int performApprove(
            Long requestId,
            String token,
            CountDownLatch ready,
            CountDownLatch start
    ) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start concurrent approves");
        }
        MvcResult result = mockMvc.perform(post("/api/v1/requests/{id}/approve", requestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn();
        return result.getResponse().getStatus();
    }

    private UserEntity persistUser(boolean trusted, boolean active) {
        UserEntity user = new UserEntity();
        user.setEmail("req-rev-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Test-" + UUID.randomUUID()));
        user.setFullName("Review Test " + UUID.randomUUID().toString().substring(0, 6));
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
                "Review Event " + UUID.randomUUID(),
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

    private RequestEntity persistPendingRequest(
            UserEntity user,
            EventEntity event,
            Instant startDate,
            Instant endDate,
            EquipmentModelEntity model,
            int quantity
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setEvent(event);
        req.setPurpose("Тест ревью " + UUID.randomUUID());
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setStatus(RequestStatus.PENDING);
        req = requestRepository.saveAndFlush(req);

        RequestItemEntity item = new RequestItemEntity();
        item.setRequest(req);
        item.setModel(model);
        item.setQuantity(quantity);
        requestItemRepository.saveAndFlush(item);

        return req;
    }
}
