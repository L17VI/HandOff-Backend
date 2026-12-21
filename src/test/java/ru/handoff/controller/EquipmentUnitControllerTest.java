package ru.handoff.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.handoff.config.SecurityConfig;
import ru.handoff.dto.CreateEquipmentUnitRequest;
import ru.handoff.dto.EquipmentUnitDto;
import ru.handoff.dto.StorageLocationDto;
import ru.handoff.dto.UpdateEquipmentUnitRequest;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.exception.GlobalExceptionHandler;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.ApiErrorResponseWriter;
import ru.handoff.security.JwtService;
import ru.handoff.security.RestAccessDeniedHandler;
import ru.handoff.security.RestAuthenticationEntryPoint;
import ru.handoff.service.EquipmentUnitService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = EquipmentUnitController.class)
@Import({
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        ApiErrorResponseWriter.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "springdoc.swagger-ui.enabled=false",
        "springdoc.api-docs.enabled=false"
})
class EquipmentUnitControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private EquipmentUnitService equipmentUnitService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserRoleRepository userRoleRepository;

    @Test
    void unauthenticatedRequestsShouldReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/equipment-units"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/equipment-units")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(put("/api/v1/equipment-units/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validUpdateJson(false)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(equipmentUnitService);
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void studentShouldReceive403OnAllEquipmentUnitEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/equipment-units"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(post("/api/v1/equipment-units")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/api/v1/equipment-units/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validUpdateJson(false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(equipmentUnitService);
    }

    @Test
    @WithMockUser(roles = "CURATOR")
    void curatorShouldReadUnitsAndBeForbiddenFromWriting() throws Exception {
        when(equipmentUnitService.getEquipmentUnits(
                12L, ConditionStatus.WORKING, OwnerInfo.UNIVERSITY, 3L, "2026-12-10", "2026-12-11", false))
                .thenReturn(List.of(sampleDto(31L, false, null)));

        MvcResult result = mockMvc.perform(get("/api/v1/equipment-units")
                        .param("modelId", "12")
                        .param("conditionStatus", "WORKING")
                        .param("ownerInfo", "UNIVERSITY")
                        .param("storageLocationId", "3")
                        .param("freeFrom", "2026-12-10")
                        .param("freeTo", "2026-12-11"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(31))
                .andExpect(jsonPath("$[0].isBookingBlocked").value(false))
                .andExpect(jsonPath("$[0].bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$[0].storageLocation.boxNumber").value("Коробка 4"))
                .andExpect(jsonPath("$[0].createdAt").value("2026-12-12T10:00:00Z"))
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get(0).has("isBookingBlocked")).isTrue();
        assertThat(json.get(0).has("bookingBlocked")).isFalse();

        mockMvc.perform(post("/api/v1/equipment-units")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/equipment-units/31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validUpdateJson(false)))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EVENT_CURATOR")
    void eventCuratorShouldReadUnitsAndBeForbiddenFromWriting() throws Exception {
        when(equipmentUnitService.getEquipmentUnits(null, null, null, null, null, null, false))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/v1/equipment-units"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(post("/api/v1/equipment-units")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/equipment-units/31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validUpdateJson(false)))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCreateAndUpdateShouldSerializeIsBookingBlockedProperly() throws Exception {
        when(equipmentUnitService.createEquipmentUnit(any(CreateEquipmentUnitRequest.class)))
                .thenReturn(sampleDto(31L, false, null));
        when(equipmentUnitService.updateEquipmentUnit(eq(31L), any(UpdateEquipmentUnitRequest.class)))
                .thenReturn(sampleDto(31L, true, "В ремонте"));

        mockMvc.perform(post("/api/v1/equipment-units")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(31))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value(nullValue()));

        mockMvc.perform(put("/api/v1/equipment-units/31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validUpdateJson(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(31))
                .andExpect(jsonPath("$.isBookingBlocked").value(true))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value("В ремонте"));

        verify(equipmentUnitService).updateEquipmentUnit(eq(31L), eq(new UpdateEquipmentUnitRequest(
                12L,
                "INV-00412",
                "SN-412",
                OwnerInfo.UNIVERSITY,
                false,
                ConditionStatus.WORKING,
                null,
                3L,
                true,
                "В ремонте"
        )));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidPayloadsAndParamsShouldReturn400BeforeService() throws Exception {
        mockMvc.perform(post("/api/v1/equipment-units")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"modelId\":0,\"inventoryNumber\":\"   \",\"storageLocationId\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.modelId").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.inventoryNumber").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.ownerInfo").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.requiresUniversityPass").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.conditionStatus").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.storageLocationId").isNotEmpty());

        mockMvc.perform(put("/api/v1/equipment-units/31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.isBookingBlocked").isNotEmpty());

        mockMvc.perform(put("/api/v1/equipment-units/not-a-number")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validUpdateJson(false)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/equipment-units")
                        .param("conditionStatus", "UNKNOWN"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(equipmentUnitService);
    }

    private String validCreateJson() throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "modelId", 12L,
                "inventoryNumber", "INV-00412",
                "serialNumber", "SN-412",
                "ownerInfo", "UNIVERSITY",
                "requiresUniversityPass", false,
                "conditionStatus", "WORKING",
                "storageLocationId", 3L
        ));
    }

    private String validUpdateJson(boolean blocked) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "modelId", 12L,
                "inventoryNumber", "INV-00412",
                "serialNumber", "SN-412",
                "ownerInfo", "UNIVERSITY",
                "requiresUniversityPass", false,
                "conditionStatus", "WORKING",
                "storageLocationId", 3L,
                "isBookingBlocked", blocked,
                "blockReason", blocked ? "В ремонте" : ""
        ));
    }

    private static EquipmentUnitDto sampleDto(Long id, boolean blocked, String blockReason) {
        return new EquipmentUnitDto(
                id,
                12L,
                "Проектор Epson EB-X41",
                "INV-00412",
                "SN-412",
                OwnerInfo.UNIVERSITY,
                false,
                ConditionStatus.WORKING,
                null,
                new StorageLocationDto(
                        3L,
                        StorageLocationType.AUDITORIUM,
                        "Корпус D",
                        "D401",
                        "Сектор B",
                        "Коробка 4",
                        null,
                        false,
                        null
                ),
                blocked,
                blockReason,
                Instant.parse("2026-12-12T10:00:00Z"),
                false,
                null
        );
    }
}
