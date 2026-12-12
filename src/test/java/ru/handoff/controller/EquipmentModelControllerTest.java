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
import ru.handoff.dto.CategorySummaryDto;
import ru.handoff.dto.CreateEquipmentModelRequest;
import ru.handoff.dto.EquipmentModelDto;
import ru.handoff.dto.TaskTypeSummaryDto;
import ru.handoff.dto.UpdateEquipmentModelRequest;
import ru.handoff.exception.GlobalExceptionHandler;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.ApiErrorResponseWriter;
import ru.handoff.security.JwtService;
import ru.handoff.security.RestAccessDeniedHandler;
import ru.handoff.security.RestAuthenticationEntryPoint;
import ru.handoff.service.EquipmentModelService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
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
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserRoleRepository userRoleRepository;

    @Test
    void unauthenticatedRequestsShouldReturn401() throws Exception {
        String validBody = "{\"name\":\"Projector\",\"categoryId\":1}";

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

        verifyNoInteractions(equipmentModelService);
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
                Instant.parse("2026-12-12T10:00:00Z")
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
                Instant.parse("2026-12-12T10:00:00Z")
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
}
