package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.CreateRecommendationRequest;
import ru.handoff.dto.EquipmentRecommendationDto;
import ru.handoff.entity.RecommendationSourceType;
import ru.handoff.service.RecommendationService;

import java.util.List;

/**
 * Endpoints for listing and managing equipment recommendations ("also borrowed with this").
 */
@RestController
@RequestMapping("/api/v1/recommendations")
@RequiredArgsConstructor
@Tag(name = "Recommendations", description = "Управление рекомендациями оборудования («с этим также берут»)")
public class RecommendationController {

    private final RecommendationService recommendationService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить список рекомендаций оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<EquipmentRecommendationDto> getRecommendations(
            @RequestParam(required = false) RecommendationSourceType sourceType,
            @RequestParam(required = false) Long sourceCategoryId,
            @RequestParam(required = false) Long sourceModelId,
            @RequestParam(required = false) Long recommendedModelId
    ) {
        return recommendationService.getRecommendations(
                sourceType, sourceCategoryId, sourceModelId, recommendedModelId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Создать рекомендацию оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public EquipmentRecommendationDto createRecommendation(
            @Valid @RequestBody CreateRecommendationRequest request
    ) {
        return recommendationService.createRecommendation(request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Удалить рекомендацию оборудования",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public void deleteRecommendation(@PathVariable Long id) {
        recommendationService.deleteRecommendation(id);
    }
}
