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
import ru.handoff.dto.CreateRecommendationRequest;
import ru.handoff.dto.EquipmentRecommendationDto;
import ru.handoff.entity.RecommendationSourceType;
import ru.handoff.exception.GlobalExceptionHandler;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.ApiErrorResponseWriter;
import ru.handoff.security.JwtService;
import ru.handoff.security.RestAccessDeniedHandler;
import ru.handoff.security.RestAuthenticationEntryPoint;
import ru.handoff.service.RecommendationService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RecommendationController.class)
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
class RecommendationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private RecommendationService recommendationService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserRoleRepository userRoleRepository;

    @Test
    void unauthenticatedRequestsShouldReturn401() throws Exception {
        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceModelId\":12,\"recommendedModelId\":45,\"recommendedQuantity\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(delete("/api/v1/recommendations/5"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(recommendationService);
    }

    @Test
    @WithMockUser(roles = "CURATOR")
    void nonAdminRequestsShouldReturn403() throws Exception {
        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceModelId\":12,\"recommendedModelId\":45,\"recommendedQuantity\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(delete("/api/v1/recommendations/5"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(recommendationService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCreateAndDeleteShouldSerializeIsMandatoryHintAndReturnExpectedStatuses() throws Exception {
        EquipmentRecommendationDto dto = new EquipmentRecommendationDto(
                5L,
                RecommendationSourceType.MODEL,
                null,
                12L,
                45L,
                "Кабель HDMI 5м",
                1,
                true,
                "Для подключения",
                Instant.parse("2026-12-12T10:00:00Z")
        );
        when(recommendationService.createRecommendation(any(CreateRecommendationRequest.class))).thenReturn(dto);

        MvcResult result = mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceModelId", 12L,
                                "recommendedModelId", 45L,
                                "recommendedQuantity", 1,
                                "isMandatoryHint", true,
                                "note", "Для подключения"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.sourceType").value("MODEL"))
                .andExpect(jsonPath("$.sourceCategoryId").value(nullValue()))
                .andExpect(jsonPath("$.sourceModelId").value(12))
                .andExpect(jsonPath("$.recommendedModelId").value(45))
                .andExpect(jsonPath("$.recommendedModelName").value("Кабель HDMI 5м"))
                .andExpect(jsonPath("$.recommendedQuantity").value(1))
                .andExpect(jsonPath("$.isMandatoryHint").value(true))
                .andExpect(jsonPath("$.mandatoryHint").doesNotExist())
                .andExpect(jsonPath("$.note").value("Для подключения"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-12T10:00:00Z"))
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.has("isMandatoryHint")).isTrue();
        assertThat(json.has("mandatoryHint")).isFalse();

        verify(recommendationService).createRecommendation(eq(new CreateRecommendationRequest(
                null,
                12L,
                45L,
                1,
                true,
                "Для подключения"
        )));

        mockMvc.perform(delete("/api/v1/recommendations/5"))
                .andExpect(status().isNoContent());

        verify(recommendationService).deleteRecommendation(5L);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidPayloadsShouldReturn400BeforeService() throws Exception {
        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceCategoryId", 0L,
                                "recommendedModelId", 0L,
                                "recommendedQuantity", 0,
                                "note", "N".repeat(256)
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.sourceCategoryId").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.recommendedModelId").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.recommendedQuantity").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.note").isNotEmpty());

        mockMvc.perform(delete("/api/v1/recommendations/not-a-number"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(recommendationService);
    }
}
