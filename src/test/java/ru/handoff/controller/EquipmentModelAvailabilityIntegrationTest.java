package ru.handoff.controller;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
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
import ru.handoff.repository.RoleRepository;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.JwtService;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EquipmentModelAvailabilityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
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
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        RequestIntegrationTestSupport.registerProperties(registry);
    }

    @Test
    void availabilityShouldValidateInputCalculateCountsWithoutLeakageAndHandleBlockedAndArchivedModels() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UserEntity student = persistUser("Секретное Имя Студента");
        assignRole(student, RoleCode.STUDENT, now.minus(1, ChronoUnit.DAYS));
        String token = jwtService.generateAccessToken(student.getId(), student.getEmail());

        EquipmentCategoryEntity category = categoryRepository.findAllByOrderByIdAsc().getFirst();
        EquipmentModelEntity model = persistModel("CalendarModel " + UUID.randomUUID(), category, false, false);
        StorageLocationEntity location = persistLocation("SECRET-BOX-99");

        EquipmentUnitEntity working1 = persistUnit(model, ConditionStatus.WORKING, false, location);
        EquipmentUnitEntity working2 = persistUnit(model, ConditionStatus.WORKING, false, location);
        persistUnit(model, ConditionStatus.DEFECTIVE, false, location);
        persistUnit(model, ConditionStatus.WORKING, true, location);

        // Occupying bookings: APPROVED on Dec 1-2 (working1), ISSUED on Dec 2 (working2)
        persistRequest(student, working1, RequestStatus.APPROVED,
                Instant.parse("2026-12-01T09:00:00Z"), Instant.parse("2026-12-02T18:00:00Z"));
        persistRequest(student, working2, RequestStatus.ISSUED,
                Instant.parse("2026-12-02T10:00:00Z"), Instant.parse("2026-12-02T20:00:00Z"));

        // Non-occupying bookings on Dec 3 (must not reduce availability)
        persistRequest(student, working1, RequestStatus.CANCELLED,
                Instant.parse("2026-12-03T09:00:00Z"), Instant.parse("2026-12-03T18:00:00Z"));
        persistRequest(student, working1, RequestStatus.REJECTED,
                Instant.parse("2026-12-03T09:00:00Z"), Instant.parse("2026-12-03T18:00:00Z"));
        persistRequest(student, working1, RequestStatus.RETURNED,
                Instant.parse("2026-12-03T09:00:00Z"), Instant.parse("2026-12-03T18:00:00Z"));

        // Blocked & archived models
        EquipmentModelEntity blockedModel = persistModel("BlockedCal " + UUID.randomUUID(), category, true, false);
        persistUnit(blockedModel, ConditionStatus.WORKING, false, location);
        EquipmentModelEntity archivedModel = persistModel("ArchivedCal " + UUID.randomUUID(), category, false, true);
        persistUnit(archivedModel, ConditionStatus.WORKING, false, location);

        entityManager.flush();
        entityManager.clear();

        // 401 without token
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-03"))
                .andExpect(status().isUnauthorized());

        // 404 nonexistent
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", 999999999L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-03"))
                .andExpect(status().isNotFound());

        // 400 validations
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("to", "2026-12-03"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "bad-date")
                        .param("to", "2026-12-03"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-12-05")
                        .param("to", "2026-12-03"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-01-01")
                        .param("to", "2026-04-01"))
                .andExpect(status().isBadRequest());

        // 200 valid 3-day range + verify no PII / boxNumber / requestId leaked
        MvcResult result = mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-03"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelId").value(model.getId()))
                .andExpect(jsonPath("$.totalWorkingUnits").value(2))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.days", hasSize(3)))
                .andExpect(jsonPath("$.days[0].date").value("2026-12-01"))
                .andExpect(jsonPath("$.days[0].totalUnits").value(2))
                .andExpect(jsonPath("$.days[0].occupiedUnits").value(1))
                .andExpect(jsonPath("$.days[0].availableUnits").value(1))
                .andExpect(jsonPath("$.days[1].date").value("2026-12-02"))
                .andExpect(jsonPath("$.days[1].totalUnits").value(2))
                .andExpect(jsonPath("$.days[1].occupiedUnits").value(2))
                .andExpect(jsonPath("$.days[1].availableUnits").value(0))
                .andExpect(jsonPath("$.days[2].date").value("2026-12-03"))
                .andExpect(jsonPath("$.days[2].totalUnits").value(2))
                .andExpect(jsonPath("$.days[2].occupiedUnits").value(0))
                .andExpect(jsonPath("$.days[2].availableUnits").value(2))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body)
                .doesNotContain("requestId")
                .doesNotContain("boxNumber")
                .doesNotContain("SECRET-BOX-99")
                .doesNotContain("Секретное Имя Студента");

        // Exactly 90 days allowed (2026-11-01 to 2027-01-29 is 90 inclusive days)
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", model.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-11-01")
                        .param("to", "2027-01-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days", hasSize(90)));

        // Blocked model -> availableUnits == 0
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", blockedModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isBookingBlocked").value(true))
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.days[0].availableUnits").value(0))
                .andExpect(jsonPath("$.days[1].availableUnits").value(0));

        // Archived model -> availableUnits == 0
        mockMvc.perform(get("/api/v1/equipment-models/{id}/availability", archivedModel.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.isArchived").value(true))
                .andExpect(jsonPath("$.days[0].availableUnits").value(0))
                .andExpect(jsonPath("$.days[1].availableUnits").value(0));
    }

    private UserEntity persistUser(String fullName) {
        UserEntity user = new UserEntity();
        user.setEmail("cal-" + UUID.randomUUID() + "@handoff.local");
        user.setPasswordHash(passwordEncoder.encode("P@ssword!" + UUID.randomUUID()));
        user.setFullName(fullName);
        user.setActive(true);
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

    private EquipmentModelEntity persistModel(
            String name,
            EquipmentCategoryEntity category,
            boolean bookingBlocked,
            boolean archived
    ) {
        EquipmentModelEntity model = new EquipmentModelEntity();
        model.setName(name);
        model.setCategory(category);
        model.setBookingBlocked(bookingBlocked);
        if (bookingBlocked) {
            model.setBlockReason("Blocked for maintenance");
        }
        model.setArchived(archived);
        if (archived) {
            model.setArchivedAt(Instant.now());
        }
        return equipmentModelRepository.saveAndFlush(model);
    }

    private StorageLocationEntity persistLocation(String boxNumber) {
        StorageLocationEntity location = new StorageLocationEntity();
        location.setLocationType(StorageLocationType.AUDITORIUM);
        location.setBuilding("Корпус D");
        location.setRoom("D734");
        location.setSector("Стеллаж C");
        location.setBoxNumber(boxNumber);
        return storageLocationRepository.saveAndFlush(location);
    }

    private EquipmentUnitEntity persistUnit(
            EquipmentModelEntity model,
            ConditionStatus conditionStatus,
            boolean archived,
            StorageLocationEntity storageLocation
    ) {
        EquipmentUnitEntity unit = new EquipmentUnitEntity();
        unit.setModel(model);
        unit.setInventoryNumber("INV-CAL-" + UUID.randomUUID());
        unit.setOwnerInfo(OwnerInfo.UNIVERSITY);
        unit.setConditionStatus(conditionStatus);
        unit.setArchived(archived);
        if (archived) {
            unit.setArchivedAt(Instant.now());
        }
        unit.setStorageLocation(storageLocation);
        return equipmentUnitRepository.saveAndFlush(unit);
    }

    private void persistRequest(
            UserEntity user,
            EquipmentUnitEntity unit,
            RequestStatus status,
            Instant startDate,
            Instant endDate
    ) {
        RequestEntity req = new RequestEntity();
        req.setUser(user);
        req.setPurpose("Calendar test " + UUID.randomUUID());
        req.setUsageLocation("D412");
        req.setUsageLocationType(UsageLocationType.UNIVERSITY_BUILDING);
        req.setStartDate(startDate);
        req.setEndDate(endDate);
        req.setStatus(status);
        if (status == RequestStatus.REJECTED) {
            req.setRejectionReason("Rejected in test");
        }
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
    }
}
