package ru.handoff.controller;

import org.junit.jupiter.api.AfterEach;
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

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RequestConcurrencyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private final List<Long> createdRequestIds = new CopyOnWriteArrayList<>();
    private final List<Long> createdUnitIds = new ArrayList<>();
    private final List<Long> createdModelIds = new ArrayList<>();
    private final List<Long> createdCategoryIds = new ArrayList<>();
    private final List<Long> createdStorageIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @AfterEach
    void cleanup() {
        deleteByIds("DELETE FROM notifications WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM notifications WHERE user_id = ?", createdUserIds);
        deleteByIds("DELETE FROM return_issues WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM request_extensions WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM request_item_units WHERE request_item_id IN (SELECT id FROM request_items WHERE request_id = ?)", createdRequestIds);
        deleteByIds("DELETE FROM request_items WHERE request_id = ?", createdRequestIds);
        deleteByIds("DELETE FROM requests WHERE id = ?", createdRequestIds);
        createdRequestIds.clear();

        deleteByIds("DELETE FROM equipment_units WHERE id = ?", createdUnitIds);
        createdUnitIds.clear();
        deleteByIds("DELETE FROM equipment_models WHERE id = ?", createdModelIds);
        createdModelIds.clear();
        deleteByIds("DELETE FROM equipment_categories WHERE id = ?", createdCategoryIds);
        createdCategoryIds.clear();
        deleteByIds("DELETE FROM storage_locations WHERE id = ?", createdStorageIds);
        createdStorageIds.clear();
        deleteByIds("DELETE FROM user_roles WHERE user_id = ?", createdUserIds);
        deleteByIds("DELETE FROM users WHERE id = ?", createdUserIds);
        createdUserIds.clear();
    }

    @Test
    void concurrentApproveOnLastUnitAllowsExactlyOneReservation() throws Exception {
        UserEntity student1 = createUser(RoleCode.STUDENT, false);
        UserEntity student2 = createUser(RoleCode.STUDENT, false);
        UserEntity curator = createUser(RoleCode.CURATOR, false);
        EquipmentUnitEntity unit = createSingleBookableUnit();

        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(10);
        Instant end = start.plus(Duration.ofHours(4));
        Long req1 = createRequestViaHttp(tokenFor(student1), unit.getModel().getId(), start, end).get("id").asLong();
        Long req2 = createRequestViaHttp(tokenFor(student2), unit.getModel().getId(), start, end).get("id").asLong();

        String curatorToken = tokenFor(curator);
        List<Integer> statuses = runConcurrently(
                () -> mockMvc.perform(post("/api/v1/requests/{id}/approve", req1)
                                .header(HttpHeaders.AUTHORIZATION, bearer(curatorToken)))
                        .andReturn().getResponse().getStatus(),
                () -> mockMvc.perform(post("/api/v1/requests/{id}/approve", req2)
                                .header(HttpHeaders.AUTHORIZATION, bearer(curatorToken)))
                        .andReturn().getResponse().getStatus()
        );

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);

        Integer activeReservations = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM request_item_units riu
                JOIN request_items ri ON ri.id = riu.request_item_id
                JOIN requests r ON r.id = ri.request_id
                WHERE riu.unit_id = ? AND r.status IN ('APPROVED', 'ISSUED', 'OVERDUE')
                """,
                Integer.class,
                unit.getId()
        );
        assertThat(activeReservations).isEqualTo(1);

        String status1 = jdbcTemplate.queryForObject("SELECT status FROM requests WHERE id = ?", String.class, req1);
        String status2 = jdbcTemplate.queryForObject("SELECT status FROM requests WHERE id = ?", String.class, req2);
        assertThat(List.of(status1, status2))
                .contains("APPROVED")
                .doesNotHaveDuplicates();
    }

    @Test
    void concurrentTrustedStudentRequestsOnLastUnitAutoApproveExactlyOne() throws Exception {
        UserEntity trusted1 = createUser(RoleCode.STUDENT, true);
        UserEntity trusted2 = createUser(RoleCode.STUDENT, true);
        EquipmentUnitEntity unit = createSingleBookableUnit();

        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(10);
        Instant end = start.plus(Duration.ofHours(4));
        String token1 = tokenFor(trusted1);
        String token2 = tokenFor(trusted2);

        List<MvcResult> results = runConcurrently(
                () -> performCreateRequest(token1, unit.getModel().getId(), start, end),
                () -> performCreateRequest(token2, unit.getModel().getId(), start, end)
        );

        List<String> requestStatuses = new ArrayList<>();
        for (MvcResult result : results) {
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
            JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
            createdRequestIds.add(json.get("id").asLong());
            requestStatuses.add(json.get("status").asString());
        }

        assertThat(requestStatuses).containsExactlyInAnyOrder("APPROVED", "PENDING");

        Integer reservations = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM request_item_units WHERE unit_id = ?",
                Integer.class,
                unit.getId()
        );
        assertThat(reservations).isEqualTo(1);
    }

    @Test
    void concurrentCancelAndPickupKeepDatabaseConsistent() throws Exception {
        UserEntity student = createUser(RoleCode.STUDENT, false);
        UserEntity curator = createUser(RoleCode.CURATOR, false);
        EquipmentUnitEntity unit = createSingleBookableUnit();

        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(5);
        Instant end = start.plus(Duration.ofHours(4));
        Long requestId = createRequestViaHttp(tokenFor(student), unit.getModel().getId(), start, end)
                .get("id").asLong();

        mockMvc.perform(post("/api/v1/requests/{id}/approve", requestId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenFor(curator))))
                .andExpect(status().isOk());

        String studentToken = tokenFor(student);
        List<Integer> statuses = runConcurrently(
                () -> mockMvc.perform(post("/api/v1/requests/{id}/cancel", requestId)
                                .header(HttpHeaders.AUTHORIZATION, bearer(studentToken)))
                        .andReturn().getResponse().getStatus(),
                () -> mockMvc.perform(post("/api/v1/requests/{id}/pickup", requestId)
                                .header(HttpHeaders.AUTHORIZATION, bearer(studentToken)))
                        .andReturn().getResponse().getStatus()
        );

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);

        String finalStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM requests WHERE id = ?", String.class, requestId);
        Integer reservationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM request_item_units WHERE unit_id = ?", Integer.class, unit.getId());
        Integer issuedAtPresent = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM requests WHERE id = ? AND actual_issued_at IS NOT NULL",
                Integer.class,
                requestId
        );

        if ("CANCELLED".equals(finalStatus)) {
            assertThat(reservationCount).isZero();
            assertThat(issuedAtPresent).isZero();
        } else {
            assertThat(finalStatus).isEqualTo("ISSUED");
            assertThat(reservationCount).isEqualTo(1);
            assertThat(issuedAtPresent).isEqualTo(1);
        }
    }

    private <T> List<T> runConcurrently(ThrowingCallable<T> first, ThrowingCallable<T> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<T> f1 = executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return first.call();
            });
            Future<T> f2 = executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return second.call();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    private JsonNode createRequestViaHttp(String token, Long modelId, Instant start, Instant end) throws Exception {
        MvcResult result = performCreateRequest(token, modelId, start, end);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        createdRequestIds.add(json.get("id").asLong());
        return json;
    }

    private MvcResult performCreateRequest(String token, Long modelId, Instant start, Instant end) throws Exception {
        return mockMvc.perform(post("/api/v1/requests")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "purpose", "Concurrency test booking",
                                "usageLocation", "Ауд. D412",
                                "usageBuilding", "Корпус D",
                                "usageLocationType", "UNIVERSITY_BUILDING",
                                "startDate", start.toString(),
                                "endDate", end.toString(),
                                "items", List.of(Map.of("modelId", modelId, "quantity", 1))
                        ))))
                .andReturn();
    }

    private UserEntity createUser(RoleCode roleCode, boolean trusted) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UserEntity user = new UserEntity();
        user.setEmail("conc-" + roleCode.name().toLowerCase() + "-" + suffix + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("Conc-" + UUID.randomUUID()));
        user.setFullName("Concurrency " + roleCode + " " + suffix);
        user.setTrusted(trusted);
        user.setActive(true);
        user = userRepository.saveAndFlush(user);
        createdUserIds.add(user.getId());

        RoleEntity role = roleRepository.findByCode(roleCode).orElseThrow();
        UserRoleEntity grant = new UserRoleEntity();
        grant.setUser(user);
        grant.setRole(role);
        grant.setValidFrom(Instant.now().minus(Duration.ofHours(1)));
        userRoleRepository.saveAndFlush(grant);
        return user;
    }

    private EquipmentUnitEntity createSingleBookableUnit() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        EquipmentCategoryEntity category = new EquipmentCategoryEntity();
        category.setCode("CONC_CAT_" + suffix.toUpperCase());
        category.setName("Concurrency Category " + suffix);
        category = categoryRepository.saveAndFlush(category);
        createdCategoryIds.add(category.getId());

        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName("Concurrency Model " + suffix);
        model.setCategory(category);
        model.setMinAdvanceHoursOverride(0);
        model.setMaxBookingDaysOverride(14);
        model = modelRepository.saveAndFlush(model);
        createdModelIds.add(model.getId());

        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(StorageLocationType.AUDITORIUM);
        location.setBuilding("Корпус D");
        location.setRoom("D401");
        location.setSector("Сектор C");
        location = storageLocationRepository.saveAndFlush(location);
        createdStorageIds.add(location.getId());

        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber("CONC-INV-" + suffix);
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setRequiresUniversityPass(false);
        unit.setConditionStatus(ConditionStatus.WORKING);
        unit.setStorageLocation(location);
        unit = unitRepository.saveAndFlush(unit);
        createdUnitIds.add(unit.getId());
        return unit;
    }

    private String tokenFor(UserEntity user) {
        return jwtService.generateAccessToken(user.getId(), user.getEmail());
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private void deleteByIds(String sql, List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String expanded = sql.replace("?", "(" + placeholders + ")").replace("= (", "IN (");
        jdbcTemplate.update(expanded, ids.toArray());
    }

    @FunctionalInterface
    private interface ThrowingCallable<T> {
        T call() throws Exception;
    }
}
