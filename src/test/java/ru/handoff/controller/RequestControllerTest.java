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
import ru.handoff.dto.ApproveRequestRequest;
import ru.handoff.dto.AssignedUnitDto;
import ru.handoff.dto.AssignedUnitStorageLocationDto;
import ru.handoff.dto.CreateExtensionRequest;
import ru.handoff.dto.CreateRequestItemRequest;
import ru.handoff.dto.CreateRequestRequest;
import ru.handoff.dto.RejectRequestRequest;
import ru.handoff.dto.RequestDetailDto;
import ru.handoff.dto.RequestEventSummaryDto;
import ru.handoff.dto.RequestItemDto;
import ru.handoff.dto.RequestStatusHistoryDto;
import ru.handoff.dto.RequestUserSummaryDto;
import ru.handoff.dto.ResolveReturnIssueRequest;
import ru.handoff.dto.ReturnIssueDto;
import ru.handoff.dto.ReturnRequestRequest;
import ru.handoff.dto.TaskTypeSummaryDto;
import ru.handoff.dto.VerifyReturnRequest;
import ru.handoff.entity.EventType;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.ReturnIssueType;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.entity.UsageLocationType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.GlobalExceptionHandler;
import ru.handoff.exception.UnprocessableEntityException;
import ru.handoff.repository.UserRepository;
import ru.handoff.repository.UserRoleRepository;
import ru.handoff.security.ActiveRoleGrant;
import ru.handoff.security.ApiErrorResponseWriter;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.security.JwtService;
import ru.handoff.security.RestAccessDeniedHandler;
import ru.handoff.security.RestAuthenticationEntryPoint;
import ru.handoff.service.RequestCancellationAndExtensionService;
import ru.handoff.service.RequestHandoverService;
import ru.handoff.service.RequestReadService;
import ru.handoff.service.RequestReviewService;
import ru.handoff.service.RequestService;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RequestController.class)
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
class RequestControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private RequestService requestService;

    @MockitoBean
    private RequestReadService requestReadService;

    @MockitoBean
    private RequestReviewService requestReviewService;

    @MockitoBean
    private RequestHandoverService requestHandoverService;

    @MockitoBean
    private RequestCancellationAndExtensionService requestCancellationAndExtensionService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserRoleRepository userRoleRepository;

    @Test
    void unauthenticatedAndNonDomainPrincipalShouldReturn401() throws Exception {
        String validJson = validCreateJson();

        mockMvc.perform(get("/api/v1/requests"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/v1/requests/104"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/approve"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Причина\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/pickup"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/return")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasIssues\":false}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/verify-return")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isComplete\":true}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(patch("/api/v1/requests/104/issues/55")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/cancel"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/extensions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEndDate\":\"2026-12-22\",\"reason\":\"Нужно дольше\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/extensions/501/approve"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests/104/extensions/501/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Занято\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        AuthenticatedUserPrincipal eventCuratorOnly = principal(RoleCode.EVENT_CURATOR, 3L);
        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(eventCuratorOnly)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(requestService, requestReadService, requestReviewService,
                requestHandoverService, requestCancellationAndExtensionService);
    }

    @Test
    void cancelAndExtensionEndpointsShouldEnforceRolesValidationAndDelegation() throws Exception {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);

        // STUDENT -> 403 on extension approve and reject
        mockMvc.perform(post("/api/v1/requests/104/extensions/501/approve")
                        .with(authentication(authFor(student))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(post("/api/v1/requests/104/extensions/501/reject")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Занято\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // 400 validation errors on /extensions and /extensions/{id}/reject before calling service
        mockMvc.perform(post("/api/v1/requests/104/extensions")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEndDate\":\"  \",\"reason\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.newEndDate").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.reason").isNotEmpty());

        mockMvc.perform(post("/api/v1/requests/104/extensions/501/reject")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.rejectionReason").isNotEmpty());

        verifyNoInteractions(requestCancellationAndExtensionService);

        RequestDetailDto cancelledDto = new RequestDetailDto(
                104L,
                new RequestUserSummaryDto(7L, "Иван", false),
                null,
                null,
                "Защита",
                "D412",
                null,
                UsageLocationType.UNIVERSITY_BUILDING,
                Instant.parse("2026-12-20T09:00:00Z"),
                Instant.parse("2026-12-20T18:00:00Z"),
                RequestStatus.CANCELLED,
                false,
                false,
                false,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-12-15T10:00:00Z"),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        RequestDetailDto extendedDto = new RequestDetailDto(
                104L,
                new RequestUserSummaryDto(7L, "Иван", false),
                null,
                null,
                "Защита",
                "D412",
                null,
                UsageLocationType.UNIVERSITY_BUILDING,
                Instant.parse("2026-12-20T09:00:00Z"),
                Instant.parse("2026-12-22T18:00:00Z"),
                RequestStatus.ISSUED,
                false,
                false,
                true,
                false,
                8L,
                Instant.parse("2026-12-15T12:00:00Z"),
                null,
                Instant.parse("2026-12-20T09:05:00Z"),
                7L,
                null,
                null,
                Instant.parse("2026-12-15T10:00:00Z"),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );

        when(requestCancellationAndExtensionService.cancelRequest(104L, student)).thenReturn(cancelledDto);
        when(requestCancellationAndExtensionService.createExtension(
                eq(104L), eq(new CreateExtensionRequest("2026-12-22", "Нужно дольше")), eq(student)))
                .thenReturn(extendedDto);
        when(requestCancellationAndExtensionService.approveExtension(104L, 501L, curator)).thenReturn(extendedDto);
        when(requestCancellationAndExtensionService.rejectExtension(
                eq(104L), eq(501L), eq(new RejectRequestRequest("Занято")), eq(curator)))
                .thenReturn(extendedDto);

        mockMvc.perform(post("/api/v1/requests/104/cancel")
                        .with(authentication(authFor(student))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/requests/104/extensions")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newEndDate\":\"2026-12-22\",\"reason\":\"Нужно дольше\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasPendingExtension").value(true));

        mockMvc.perform(post("/api/v1/requests/104/extensions/501/approve")
                        .with(authentication(authFor(curator))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/requests/104/extensions/501/reject")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Занято\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void handoverEndpointsShouldEnforceRolesJacksonIsPrefixMappingAndValidation() throws Exception {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal eventCurator = principal(20L, RoleCode.EVENT_CURATOR, 3L);
        AuthenticatedUserPrincipal admin = principal(1L, RoleCode.ADMIN, null);

        // STUDENT -> 403 on verify-return
        mockMvc.perform(post("/api/v1/requests/104/verify-return")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isComplete\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // STUDENT, CURATOR, EVENT_CURATOR -> 403 on PATCH /issues/{issueId}
        for (AuthenticatedUserPrincipal nonAdmin : List.of(student, curator, eventCurator)) {
            mockMvc.perform(patch("/api/v1/requests/104/issues/55")
                            .with(authentication(authFor(nonAdmin)))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"isResolved\":true}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403));
        }

        // Validation errors -> 400 before calling service
        mockMvc.perform(post("/api/v1/requests/104/return")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.hasIssues").isNotEmpty());

        mockMvc.perform(post("/api/v1/requests/104/return")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "hasIssues": true,
                                  "issues": [
                                    { "unitId": 0, "issueType": "DAMAGE", "description": "  " }
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/v1/requests/104/return")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "hasIssues": true,
                                  "issues": [
                                    { "unitId": 31, "issueType": "UNKNOWN_TYPE", "description": "Сломалось" }
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/v1/requests/104/verify-return")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.isComplete").isNotEmpty());

        mockMvc.perform(patch("/api/v1/requests/104/issues/55")
                        .with(authentication(authFor(admin)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.isResolved").isNotEmpty());

        verifyNoInteractions(requestHandoverService);

        RequestDetailDto issuedDto = new RequestDetailDto(
                104L,
                new RequestUserSummaryDto(7L, "Иван", false),
                null,
                null,
                "Защита",
                "D412",
                null,
                UsageLocationType.UNIVERSITY_BUILDING,
                Instant.parse("2026-12-20T09:00:00Z"),
                Instant.parse("2026-12-20T18:00:00Z"),
                RequestStatus.ISSUED,
                false,
                false,
                false,
                false,
                8L,
                Instant.parse("2026-12-15T12:00:00Z"),
                null,
                Instant.parse("2026-12-20T09:05:00Z"),
                7L,
                null,
                null,
                Instant.parse("2026-12-15T10:00:00Z"),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );

        when(requestHandoverService.pickupRequest(104L, student)).thenReturn(issuedDto);
        when(requestHandoverService.returnRequest(eq(104L), eq(new ReturnRequestRequest(false, null)), eq(student)))
                .thenReturn(issuedDto);
        when(requestHandoverService.verifyReturn(eq(104L), eq(new VerifyReturnRequest(true, null)), eq(curator)))
                .thenReturn(issuedDto);
        when(requestHandoverService.resolveReturnIssue(
                eq(104L), eq(55L), eq(new ResolveReturnIssueRequest(true, "Возместил")), eq(admin)))
                .thenReturn(issuedDto);

        mockMvc.perform(post("/api/v1/requests/104/pickup")
                        .with(authentication(authFor(student))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        mockMvc.perform(post("/api/v1/requests/104/return")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasIssues\":false}"))
                .andExpect(status().isOk());

        // Jackson 3 @JsonProperty("isComplete") and @JsonProperty("isResolved") exact binding verification
        mockMvc.perform(post("/api/v1/requests/104/verify-return")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isComplete\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/requests/104/issues/55")
                        .with(authentication(authFor(admin)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isResolved\":true,\"resolutionNotes\":\"Возместил\"}"))
                .andExpect(status().isOk());

        verify(requestHandoverService).verifyReturn(eq(104L), eq(new VerifyReturnRequest(true, null)), eq(curator));
        verify(requestHandoverService).resolveReturnIssue(
                eq(104L), eq(55L), eq(new ResolveReturnIssueRequest(true, "Возместил")), eq(admin));
    }

    @Test
    void approveAndRejectShouldEnforceRoleAndValidationAndAllowEmptyApproveBody() throws Exception {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);

        // STUDENT -> 403 on approve and reject
        mockMvc.perform(post("/api/v1/requests/104/approve")
                        .with(authentication(authFor(student))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(post("/api/v1/requests/104/reject")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Причина\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Blank rejectionReason -> 400 before calling service
        mockMvc.perform(post("/api/v1/requests/104/reject")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.rejectionReason").isNotEmpty());

        verifyNoInteractions(requestReviewService);

        RequestDetailDto approvedDto = new RequestDetailDto(
                104L,
                new RequestUserSummaryDto(7L, "Иван", false),
                null,
                null,
                "Защита",
                "D412",
                null,
                UsageLocationType.UNIVERSITY_BUILDING,
                Instant.parse("2026-12-20T09:00:00Z"),
                Instant.parse("2026-12-20T18:00:00Z"),
                RequestStatus.APPROVED,
                false,
                false,
                false,
                false,
                8L,
                Instant.parse("2026-12-15T12:00:00Z"),
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-12-15T10:00:00Z"),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        when(requestReviewService.approveRequest(eq(104L), eq(null), eq(curator))).thenReturn(approvedDto);
        when(requestReviewService.approveRequest(eq(104L), any(ApproveRequestRequest.class), eq(curator)))
                .thenReturn(approvedDto);
        when(requestReviewService.rejectRequest(eq(104L), any(RejectRequestRequest.class), eq(curator)))
                .thenReturn(approvedDto);

        // POST /approve without body -> 200
        mockMvc.perform(post("/api/v1/requests/104/approve")
                        .with(authentication(authFor(curator))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // POST /approve with manual unitAssignments -> 200
        mockMvc.perform(post("/api/v1/requests/104/approve")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"unitAssignments\":[{\"requestItemId\":201,\"unitIds\":[31]}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // POST /reject with valid reason -> 200
        mockMvc.perform(post("/api/v1/requests/104/reject")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Нет оборудования\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void mockUserWithoutDomainPrincipalShouldReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/requests"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/v1/requests/104"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/v1/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verifyNoInteractions(requestService, requestReadService);
    }

    @Test
    void invalidGetParamsAndDateFormatShouldReturn400() throws Exception {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);

        mockMvc.perform(get("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/requests/not-an-id")
                        .with(authentication(authFor(student))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(requestReadService);

        when(requestReadService.getRequests(
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null),
                eq("bad-date"), eq(null), eq(student)))
                .thenThrow(new BadRequestException("dateFrom must be a valid ISO 8601 date-time"));

        mockMvc.perform(get("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .param("dateFrom", "bad-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void studentCuratorAndAdminShouldBePermittedAndSerializePendingVsApprovedContract() throws Exception {
        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        AuthenticatedUserPrincipal curator = principal(8L, RoleCode.CURATOR, null);
        AuthenticatedUserPrincipal admin = principal(9L, RoleCode.ADMIN, null);

        RequestDetailDto pendingDto = new RequestDetailDto(
                104L,
                new RequestUserSummaryDto(7L, "Иванов Иван", false),
                new RequestEventSummaryDto(3L, "День открытых дверей", EventType.INTERNAL),
                new TaskTypeSummaryDto(2L, "DEFENSE", "Защита"),
                "Защита проекта",
                "Аудитория D412",
                "Корпус D",
                UsageLocationType.UNIVERSITY_BUILDING,
                Instant.parse("2026-12-20T09:00:00Z"),
                Instant.parse("2026-12-20T18:00:00Z"),
                RequestStatus.PENDING,
                true,
                false,
                false,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-12-15T10:00:00Z"),
                List.of(new RequestItemDto(201L, 12L, "Проектор", 1, List.of())),
                List.of(),
                List.of(new ReturnIssueDto(
                        55L,
                        31L,
                        7L,
                        ReturnIssueType.DAMAGE,
                        "Тестовый инцидент",
                        List.of("a.jpg"),
                        false,
                        null,
                        Instant.parse("2026-12-15T10:05:00Z")
                )),
                List.of()
        );

        RequestDetailDto approvedDto = new RequestDetailDto(
                105L,
                new RequestUserSummaryDto(8L, "Анна Доверенная", true),
                null,
                null,
                "Тест автоодобрения",
                "Аудитория D401",
                "Корпус D",
                UsageLocationType.UNIVERSITY_BUILDING,
                Instant.parse("2026-12-21T09:00:00Z"),
                Instant.parse("2026-12-21T18:00:00Z"),
                RequestStatus.APPROVED,
                false,
                false,
                false,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-12-15T10:00:00Z"),
                List.of(new RequestItemDto(
                        202L,
                        12L,
                        "Проектор",
                        1,
                        List.of(new AssignedUnitDto(
                                31L,
                                "INV-00412",
                                OwnerInfo.UNIVERSITY,
                                new AssignedUnitStorageLocationDto(
                                        StorageLocationType.AUDITORIUM,
                                        "Корпус D",
                                        "D401",
                                        "Сектор B",
                                        "Коробка 4"
                                )
                        ))
                )),
                List.of(),
                List.of(),
                List.of()
        );

        when(requestService.createRequest(any(CreateRequestRequest.class), eq(student.id())))
                .thenReturn(pendingDto);
        when(requestService.createRequest(any(CreateRequestRequest.class), eq(curator.id())))
                .thenReturn(approvedDto);
        when(requestService.createRequest(any(CreateRequestRequest.class), eq(admin.id())))
                .thenReturn(approvedDto);

        MvcResult pendingResult = mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(104))
                .andExpect(jsonPath("$.user.id").value(7))
                .andExpect(jsonPath("$.user.isTrusted").value(false))
                .andExpect(jsonPath("$.user.trusted").doesNotExist())
                .andExpect(jsonPath("$.isReturnVerified").value(false))
                .andExpect(jsonPath("$.returnVerified").doesNotExist())
                .andExpect(jsonPath("$.inQueue").value(true))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(0)))
                .andExpect(jsonPath("$.extensions", hasSize(0)))
                .andExpect(jsonPath("$.returnIssues[0].isResolved").value(false))
                .andExpect(jsonPath("$.returnIssues[0].resolved").doesNotExist())
                .andReturn();

        JsonNode pendingJson = objectMapper.readTree(pendingResult.getResponse().getContentAsString());
        assertThat(pendingJson.get("user").has("isTrusted")).isTrue();
        assertThat(pendingJson.get("user").has("trusted")).isFalse();
        assertThat(pendingJson.has("isReturnVerified")).isTrue();
        assertThat(pendingJson.has("returnVerified")).isFalse();

        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(curator)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(105))
                .andExpect(jsonPath("$.user.isTrusted").value(true))
                .andExpect(jsonPath("$.event").value(nullValue()))
                .andExpect(jsonPath("$.taskType").value(nullValue()))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.items[0].assignedUnits", hasSize(1)))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].unitId").value(31))
                .andExpect(jsonPath("$.items[0].assignedUnits[0].storageLocation.boxNumber").value("Коробка 4"));

        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(admin)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(105));

        verify(requestService, times(3)).createRequest(any(CreateRequestRequest.class), any());
    }

    @Test
    void invalidInputPayloadsShouldReturn400BeforeCallingService() throws Exception {
        AuthenticatedUserPrincipal student = principal(RoleCode.STUDENT, null);

        // Malformed JSON
        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Invalid enum value
        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "purpose", "Цель",
                                "usageLocation", "Ауд. 1",
                                "usageLocationType", "BAD_TYPE",
                                "startDate", "2026-12-20",
                                "endDate", "2026-12-20",
                                "items", List.of(Map.of("modelId", 1, "quantity", 1))
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Blank purpose, blank usageLocation, empty items, non-positive eventId/taskTypeId
        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "eventId", 0,
                                "taskTypeId", -1,
                                "purpose", "   ",
                                "usageLocation", "",
                                "startDate", " ",
                                "endDate", "",
                                "items", List.of()
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.eventId").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.taskTypeId").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.purpose").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.usageLocation").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.startDate").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.endDate").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.items").isNotEmpty());

        // quantity < 1 and modelId <= 0
        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "purpose", "Цель",
                                "usageLocation", "Ауд. 1",
                                "startDate", "2026-12-20",
                                "endDate", "2026-12-20",
                                "items", List.of(Map.of("modelId", 0, "quantity", 0))
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // null item inside items
        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "purpose": "Цель",
                                  "usageLocation": "Ауд. 1",
                                  "startDate": "2026-12-20",
                                  "endDate": "2026-12-20",
                                  "items": [null]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(requestService);
    }

    @Test
    void service400And422ExceptionsShouldMapToExpectedHttpStatuses() throws Exception {
        AuthenticatedUserPrincipal student = principal(RoleCode.STUDENT, null);

        when(requestService.createRequest(any(CreateRequestRequest.class), eq(student.id())))
                .thenThrow(new BadRequestException("Duplicate modelId in items: 12"))
                .thenThrow(new UnprocessableEntityException("Model is blocked"));

        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Duplicate modelId in items: 12"));

        mockMvc.perform(post("/api/v1/requests")
                        .with(authentication(authFor(student)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validCreateJson()))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value("Model is blocked"));
    }

    private String validCreateJson() throws Exception {
        return objectMapper.writeValueAsString(new CreateRequestRequest(
                3L,
                2L,
                "Защита проекта",
                "Аудитория D412",
                "Корпус D",
                UsageLocationType.UNIVERSITY_BUILDING,
                "2026-12-20",
                "2026-12-20",
                List.of(new CreateRequestItemRequest(12L, 1))
        ));
    }

    @Test
    void getRequestHistoryShouldRequireAuthAndSerializeChronologicalEntries() throws Exception {
        mockMvc.perform(get("/api/v1/requests/104/history"))
                .andExpect(status().isUnauthorized());

        AuthenticatedUserPrincipal student = principal(7L, RoleCode.STUDENT, null);
        List<RequestStatusHistoryDto> entries = List.of(
                new RequestStatusHistoryDto(
                        1L,
                        null,
                        RequestStatus.PENDING,
                        7L,
                        "Иван Студент",
                        null,
                        Instant.parse("2026-12-15T10:00:00Z")
                ),
                new RequestStatusHistoryDto(
                        2L,
                        RequestStatus.PENDING,
                        RequestStatus.EXPIRED,
                        null,
                        null,
                        "Automatically expired after start date",
                        Instant.parse("2026-12-20T09:00:00Z")
                )
        );
        when(requestReadService.getRequestHistory(104L, student)).thenReturn(entries);

        mockMvc.perform(get("/api/v1/requests/104/history")
                        .with(authentication(authFor(student))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].fromStatus").value(nullValue()))
                .andExpect(jsonPath("$[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].changedByUserId").value(7))
                .andExpect(jsonPath("$[0].changedByFullName").value("Иван Студент"))
                .andExpect(jsonPath("$[0].changedAt").value("2026-12-15T10:00:00Z"))
                .andExpect(jsonPath("$[1].fromStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].toStatus").value("EXPIRED"))
                .andExpect(jsonPath("$[1].changedByUserId").value(nullValue()))
                .andExpect(jsonPath("$[1].comment").value("Automatically expired after start date"));
    }

    private static AuthenticatedUserPrincipal principal(RoleCode roleCode, Long eventId) {
        return principal(10L, roleCode, eventId);
    }

    private static AuthenticatedUserPrincipal principal(Long id, RoleCode roleCode, Long eventId) {
        return new AuthenticatedUserPrincipal(
                id,
                roleCode.name().toLowerCase() + "@handoff.local",
                "Test " + roleCode.name(),
                false,
                true,
                List.of(new ActiveRoleGrant(roleCode, eventId, Instant.now().minusSeconds(60), null))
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
