package ru.handoff.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.handoff.config.SecurityConfig;
import ru.handoff.dto.CategorySummaryDto;
import ru.handoff.dto.CreateEquipmentModelRequest;
import ru.handoff.dto.DailyAvailabilityDto;
import ru.handoff.dto.EquipmentModelDetailDto;
import ru.handoff.dto.EquipmentModelDto;
import ru.handoff.dto.ModelAvailabilityCalendarDto;
import ru.handoff.dto.ModelRecommendationDto;
import ru.handoff.dto.TaskTypeSummaryDto;
import ru.handoff.dto.UpdateEquipmentModelRequest;
import ru.handoff.entity.RecommendationSourceType;
import ru.handoff.entity.RoleCode;
import ru.handoff.exception.ForbiddenException;
import ru.handoff.exception.GlobalExceptionHandler;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.ApiErrorResponseWriter;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.security.JwtService;
import ru.handoff.security.RestAccessDeniedHandler;
import ru.handoff.security.RestAuthenticationEntryPoint;
import ru.handoff.service.EquipmentCatalogService;
import ru.handoff.service.EquipmentModelService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = EquipmentModelController.class)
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
class EquipmentModelControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private EquipmentModelService equipmentModelService;

    @MockitoBean
    private EquipmentCatalogService equipmentCatalogService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserRoleRepository userRoleRepository;

    @Test
    void unauthenticatedRequestsShouldReturn401() throws Exception {
        String validBody = "{\"name\":\"Projector\",\"categoryId\":1}";

        mockMvc.perform(get("/api/v1/equipment-models"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/v1/equipment-models/12"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/equipment-models")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(put("/api/v1/equipment-models/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Projector\",\"categoryId\":1,\"isBookingBlocked\":false}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(equipmentModelService, equipmentCatalogService);
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void catalogGetWithNonDomainPrincipalShouldReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/equipment-models"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(equipmentCatalogService);
    }

    @Test
    void getCatalogAndDetailShouldSerializeExpectedJsonAndEnforceIncludeBlockedRoleCheck() throws Exception {
        AuthenticatedUserPrincipal studentPrincipal = principal(RoleCode.STUDENT);
        AuthenticatedUserPrincipal adminPrincipal = principal(RoleCode.ADMIN);

        EquipmentModelDetailDto detailDto = new EquipmentModelDetailDto(
                12L,
                "Проектор Epson EB-X41",
                "Epson",
                "EB-X41",
                new CategorySummaryDto(1L, "PROJECTOR", "Проекторы"),
                "https://cdn.example.com/epson.jpg",
                Map.of("lumens", 3600),
                false,
                null,
                14,
                24,
                14,
                null,
                List.of(new TaskTypeSummaryDto(1L, "EXHIBITION", "Выставка")),
                true,
                null,
                3,
                2,
                List.of("Корпус D, ауд. D401, Сектор B"),
                List.of(new ModelRecommendationDto(
                        5L,
                        RecommendationSourceType.MODEL,
                        45L,
                        "Кабель HDMI 5м",
                        1,
                        true,
                        "Для подключения"
                )),
                false,
                null
        );

        when(equipmentCatalogService.getCatalog(
                1L, 2L, "2026-12-20", "2026-12-21", "Epson", false, false, studentPrincipal))
                .thenReturn(List.of(detailDto));
        when(equipmentCatalogService.getCatalog(
                null, null, null, null, null, true, false, studentPrincipal))
                .thenThrow(new ForbiddenException("Only ADMIN can request blocked models"));
        when(equipmentCatalogService.getCatalog(
                null, null, null, null, null, true, false, adminPrincipal))
                .thenReturn(List.of(detailDto));
        when(equipmentCatalogService.getModelDetails(12L, "2026-12-20", "2026-12-21"))
                .thenReturn(detailDto);
        when(equipmentCatalogService.getModelDetails(999L, null, null))
                .thenThrow(new ResourceNotFoundException("Not found"));

        MvcResult listResult = mockMvc.perform(get("/api/v1/equipment-models")
                        .with(authentication(authFor(studentPrincipal)))
                        .param("categoryId", "1")
                        .param("taskTypeId", "2")
                        .param("startDate", "2026-12-20")
                        .param("endDate", "2026-12-21")
                        .param("search", "Epson"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(12))
                .andExpect(jsonPath("$[0].isBookingBlocked").value(false))
                .andExpect(jsonPath("$[0].bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$[0].effectiveMaxBookingDays").value(14))
                .andExpect(jsonPath("$[0].effectiveMinAdvanceHours").value(24))
                .andExpect(jsonPath("$[0].maxBookingDaysOverride").value(14))
                .andExpect(jsonPath("$[0].minAdvanceHoursOverride").value(nullValue()))
                .andExpect(jsonPath("$[0].bookable").value(true))
                .andExpect(jsonPath("$[0].availabilityNote").value(nullValue()))
                .andExpect(jsonPath("$[0].totalWorkingUnits").value(3))
                .andExpect(jsonPath("$[0].availableUnitsCount").value(2))
                .andExpect(jsonPath("$[0].storageSectors[0]").value("Корпус D, ауд. D401, Сектор B"))
                .andExpect(jsonPath("$[0].recommendations[0].isMandatoryHint").value(true))
                .andExpect(jsonPath("$[0].recommendations[0].mandatoryHint").doesNotExist())
                .andReturn();

        JsonNode listJson = objectMapper.readTree(listResult.getResponse().getContentAsString());
        assertThat(listJson.get(0).has("isBookingBlocked")).isTrue();
        assertThat(listJson.get(0).has("bookingBlocked")).isFalse();
        assertThat(listJson.get(0).get("recommendations").get(0).has("isMandatoryHint")).isTrue();
        assertThat(listJson.get(0).get("recommendations").get(0).has("mandatoryHint")).isFalse();

        mockMvc.perform(get("/api/v1/equipment-models")
                        .with(authentication(authFor(studentPrincipal)))
                        .param("includeBlocked", "true"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/v1/equipment-models")
                        .with(authentication(authFor(adminPrincipal)))
                        .param("includeBlocked", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(get("/api/v1/equipment-models/12")
                        .with(authentication(authFor(studentPrincipal)))
                        .param("startDate", "2026-12-20")
                        .param("endDate", "2026-12-21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(12))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.maxBookingDaysOverride").value(14))
                .andExpect(jsonPath("$.minAdvanceHoursOverride").value(nullValue()))
                .andExpect(jsonPath("$.recommendations[0].isMandatoryHint").value(true));

        mockMvc.perform(get("/api/v1/equipment-models/999")
                        .with(authentication(authFor(studentPrincipal))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void invalidGetParamsShouldReturn400BeforeCallingService() throws Exception {
        AuthenticatedUserPrincipal student = principal(RoleCode.STUDENT);

        mockMvc.perform(get("/api/v1/equipment-models/not-an-id")
                        .with(authentication(authFor(student))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/equipment-models")
                        .with(authentication(authFor(student)))
                        .param("categoryId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/equipment-models")
                        .with(authentication(authFor(student)))
                        .param("taskTypeId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/equipment-models")
                        .with(authentication(authFor(student)))
                        .param("includeBlocked", "not-a-boolean"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(equipmentCatalogService, equipmentModelService);
    }

    @Test
    @WithMockUser(roles = "CURATOR")
    void nonAdminRequestsShouldReturn403() throws Exception {
        mockMvc.perform(post("/api/v1/equipment-models")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Projector\",\"categoryId\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/api/v1/equipment-models/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Projector\",\"categoryId\":1,\"isBookingBlocked\":false}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(equipmentModelService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createAndUpdateShouldSerializeIsBookingBlockedPropertyAndReturnExpectedPayloads() throws Exception {
        Map<String, Object> specs = new LinkedHashMap<>();
        specs.put("lumens", 3600);
        specs.put("ports", List.of("HDMI", "VGA"));

        EquipmentModelDto createdDto = new EquipmentModelDto(
                12L,
                "Проектор Epson EB-X41",
                "Epson",
                "EB-X41",
                new CategorySummaryDto(1L, "PROJECTOR", "Проекторы"),
                "https://cdn.example.com/epson.jpg",
                specs,
                false,
                null,
                null,
                24,
                14,
                24,
                List.of(new TaskTypeSummaryDto(1L, "EXHIBITION", "Выставка")),
                Instant.parse("2026-12-12T10:00:00Z"),
                false,
                null
        );

        when(equipmentModelService.createEquipmentModel(any(CreateEquipmentModelRequest.class)))
                .thenReturn(createdDto);

        MvcResult createResult = mockMvc.perform(post("/api/v1/equipment-models")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Проектор Epson EB-X41",
                                "brand", "Epson",
                                "model", "EB-X41",
                                "categoryId", 1L,
                                "photoUrl", "https://cdn.example.com/epson.jpg",
                                "specs", specs,
                                "minAdvanceHoursOverride", 24,
                                "allowedTaskTypeIds", List.of(1L)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(12))
                .andExpect(jsonPath("$.isBookingBlocked").value(false))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value(nullValue()))
                .andExpect(jsonPath("$.effectiveMaxBookingDays").value(14))
                .andExpect(jsonPath("$.effectiveMinAdvanceHours").value(24))
                .andExpect(jsonPath("$.allowedTaskTypes", hasSize(1)))
                .andExpect(jsonPath("$.createdAt").value("2026-12-12T10:00:00Z"))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        assertThat(createdJson.has("isBookingBlocked")).isTrue();
        assertThat(createdJson.has("bookingBlocked")).isFalse();

        EquipmentModelDto updatedDto = new EquipmentModelDto(
                12L,
                "Проектор Epson EB-X41",
                "Epson",
                "EB-X41",
                new CategorySummaryDto(1L, "PROJECTOR", "Проекторы"),
                "equipment/epson/main.jpg",
                Map.of(),
                true,
                "Требует чистки фильтра",
                7,
                12,
                7,
                12,
                List.of(),
                Instant.parse("2026-12-12T10:00:00Z"),
                false,
                null
        );

        when(equipmentModelService.updateEquipmentModel(eq(12L), any(UpdateEquipmentModelRequest.class)))
                .thenReturn(updatedDto);

        MvcResult updateResult = mockMvc.perform(put("/api/v1/equipment-models/12")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Проектор Epson EB-X41",
                                "brand", "Epson",
                                "model", "EB-X41",
                                "categoryId", 1L,
                                "photoUrl", "equipment/epson/main.jpg",
                                "maxBookingDaysOverride", 7,
                                "minAdvanceHoursOverride", 12,
                                "isBookingBlocked", true,
                                "blockReason", "Требует чистки фильтра"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isBookingBlocked").value(true))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.blockReason").value("Требует чистки фильтра"))
                .andReturn();

        JsonNode updatedJson = objectMapper.readTree(updateResult.getResponse().getContentAsString());
        assertThat(updatedJson.has("isBookingBlocked")).isTrue();
        assertThat(updatedJson.has("bookingBlocked")).isFalse();
        verify(equipmentModelService).updateEquipmentModel(eq(12L), eq(new UpdateEquipmentModelRequest(
                "Проектор Epson EB-X41",
                "Epson",
                "EB-X41",
                1L,
                "equipment/epson/main.jpg",
                null,
                7,
                12,
                null,
                true,
                "Требует чистки фильтра"
        )));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidRequestPayloadsShouldReturn400BeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/equipment-models")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \",\"categoryId\":0,\"maxBookingDaysOverride\":0,\"minAdvanceHoursOverride\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.name").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.categoryId").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.maxBookingDaysOverride").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.minAdvanceHoursOverride").isNotEmpty());

        mockMvc.perform(post("/api/v1/equipment-models")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valid\",\"categoryId\":1,\"specs\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(put("/api/v1/equipment-models/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valid\",\"categoryId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.isBookingBlocked").isNotEmpty());

        mockMvc.perform(put("/api/v1/equipment-models/not-an-id")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valid\",\"categoryId\":1,\"isBookingBlocked\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(equipmentModelService);
    }

    @Test
    void getAvailabilityShouldRequireAuthValidateParamsAndSerializeBooleanFlags() throws Exception {
        mockMvc.perform(get("/api/v1/equipment-models/10/availability")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-02"))
                .andExpect(status().isUnauthorized());

        AuthenticatedUserPrincipal student = principal(RoleCode.STUDENT);
        mockMvc.perform(get("/api/v1/equipment-models/10/availability")
                        .with(authentication(authFor(student))))
                .andExpect(status().isBadRequest());

        ModelAvailabilityCalendarDto dto = new ModelAvailabilityCalendarDto(
                10L,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 2),
                2,
                true,
                false,
                List.of(
                        new DailyAvailabilityDto(LocalDate.of(2026, 12, 1), 2, 0, 0),
                        new DailyAvailabilityDto(LocalDate.of(2026, 12, 2), 2, 0, 0)
                )
        );
        when(equipmentCatalogService.getModelAvailability(10L, "2026-12-01", "2026-12-02"))
                .thenReturn(dto);

        mockMvc.perform(get("/api/v1/equipment-models/10/availability")
                        .with(authentication(authFor(student)))
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelId").value(10))
                .andExpect(jsonPath("$.isBookingBlocked").value(true))
                .andExpect(jsonPath("$.bookingBlocked").doesNotExist())
                .andExpect(jsonPath("$.isArchived").value(false))
                .andExpect(jsonPath("$.archived").doesNotExist())
                .andExpect(jsonPath("$.days", hasSize(2)))
                .andExpect(jsonPath("$.days[0].date").value("2026-12-01"))
                .andExpect(jsonPath("$.days[0].availableUnits").value(0));
    }

    private static AuthenticatedUserPrincipal principal(RoleCode roleCode) {
        return new AuthenticatedUserPrincipal(
                10L,
                roleCode.name().toLowerCase() + "@handoff.local",
                "Test " + roleCode.name(),
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, null, Instant.now().minusSeconds(60), null))
        );
    }

    private static Authentication authFor(AuthenticatedUserPrincipal principal) {
        return UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                principal.toAuthorities()
        );
    }
}
