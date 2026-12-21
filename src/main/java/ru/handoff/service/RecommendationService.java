package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.CreateRecommendationRequest;
import ru.handoff.dto.EquipmentRecommendationDto;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentRecommendationEntity;
import ru.handoff.entity.RecommendationSourceType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentRecommendationRepository;

import java.util.List;
import java.util.Objects;

/**
 * Service managing equipment recommendations ("also borrowed with this").
 */
@Service
@RequiredArgsConstructor
public class RecommendationService {

    private static final int MAX_NOTE_LENGTH = 255;

    private final EquipmentRecommendationRepository recommendationRepository;
    private final EquipmentCategoryRepository equipmentCategoryRepository;
    private final EquipmentModelRepository equipmentModelRepository;

    @Transactional(readOnly = true)
    public List<EquipmentRecommendationDto> getRecommendations(
            RecommendationSourceType sourceType,
            Long sourceCategoryId,
            Long sourceModelId,
            Long recommendedModelId
    ) {
        if (sourceCategoryId != null && sourceCategoryId <= 0) {
            throw new BadRequestException("sourceCategoryId must be a positive number");
        }
        if (sourceModelId != null && sourceModelId <= 0) {
            throw new BadRequestException("sourceModelId must be a positive number");
        }
        if (recommendedModelId != null && recommendedModelId <= 0) {
            throw new BadRequestException("recommendedModelId must be a positive number");
        }
        if (sourceCategoryId != null && sourceModelId != null) {
            throw new BadRequestException(
                    "sourceCategoryId and sourceModelId cannot be specified together");
        }
        if (sourceType == RecommendationSourceType.CATEGORY && sourceModelId != null) {
            throw new BadRequestException(
                    "sourceModelId cannot be specified when sourceType is CATEGORY");
        }
        if (sourceType == RecommendationSourceType.MODEL && sourceCategoryId != null) {
            throw new BadRequestException(
                    "sourceCategoryId cannot be specified when sourceType is MODEL");
        }

        boolean onlyCategory = sourceType == RecommendationSourceType.CATEGORY;
        boolean onlyModel = sourceType == RecommendationSourceType.MODEL;

        return recommendationRepository.findAllFilteredWithDetails(
                        onlyCategory,
                        onlyModel,
                        sourceCategoryId,
                        sourceModelId,
                        recommendedModelId
                ).stream()
                .map(EquipmentRecommendationDto::from)
                .toList();
    }

    @Transactional
    public EquipmentRecommendationDto createRecommendation(CreateRecommendationRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        Long sourceCategoryId = request.sourceCategoryId();
        Long sourceModelId = request.sourceModelId();
        boolean hasCategory = sourceCategoryId != null;
        boolean hasModel = sourceModelId != null;

        if (hasCategory == hasModel) {
            throw new BadRequestException(
                    "Exactly one of sourceCategoryId or sourceModelId must be provided");
        }
        if (hasCategory && sourceCategoryId <= 0) {
            throw new BadRequestException("sourceCategoryId must be a positive number");
        }
        if (hasModel && sourceModelId <= 0) {
            throw new BadRequestException("sourceModelId must be a positive number");
        }

        Long recommendedModelId = request.recommendedModelId();
        if (recommendedModelId == null || recommendedModelId <= 0) {
            throw new BadRequestException("recommendedModelId must be a positive number");
        }
        if (request.recommendedQuantity() == null || request.recommendedQuantity() < 1) {
            throw new BadRequestException("recommendedQuantity must be at least 1");
        }
        if (hasModel && sourceModelId.equals(recommendedModelId)) {
            throw new BadRequestException("sourceModelId and recommendedModelId must not be equal");
        }

        String note = TextNormalizer.normalizeOptionalBounded(request.note(), MAX_NOTE_LENGTH, "Note");
        boolean mandatoryHint = Boolean.TRUE.equals(request.isMandatoryHint());

        EquipmentModelEntity recommendedModel = findModelOrThrow(recommendedModelId);
        if (recommendedModel.isArchived()) {
            throw new ConflictException(
                    "Cannot create recommendation for archived equipment model with id " + recommendedModelId);
        }

        EquipmentRecommendationEntity entity = new EquipmentRecommendationEntity();
        entity.setRecommendedModel(recommendedModel);
        entity.setRecommendedQuantity(request.recommendedQuantity());
        entity.setMandatoryHint(mandatoryHint);
        entity.setNote(note);

        if (hasCategory) {
            EquipmentCategoryEntity sourceCategory = equipmentCategoryRepository.findById(sourceCategoryId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Equipment category with id " + sourceCategoryId + " was not found"));
            if (recommendationRepository.existsBySourceCategoryIdAndRecommendedModelId(
                    sourceCategoryId, recommendedModelId)) {
                throw new ConflictException(
                        "Recommendation from category " + sourceCategoryId
                                + " to model " + recommendedModelId + " already exists");
            }
            entity.setSourceCategory(sourceCategory);
        } else {
            EquipmentModelEntity sourceModel = findModelOrThrow(sourceModelId);
            if (sourceModel.isArchived()) {
                throw new ConflictException(
                        "Cannot create recommendation from archived equipment model with id " + sourceModelId);
            }
            if (recommendationRepository.existsBySourceModelIdAndRecommendedModelId(
                    sourceModelId, recommendedModelId)) {
                throw new ConflictException(
                        "Recommendation from model " + sourceModelId
                                + " to model " + recommendedModelId + " already exists");
            }
            entity.setSourceModel(sourceModel);
        }

        try {
            return EquipmentRecommendationDto.from(recommendationRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Recommendation already exists");
        }
    }

    @Transactional
    public void deleteRecommendation(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        EquipmentRecommendationEntity entity = recommendationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment recommendation with id " + id + " was not found"));
        recommendationRepository.delete(entity);
        recommendationRepository.flush();
    }

    private EquipmentModelEntity findModelOrThrow(Long modelId) {
        return equipmentModelRepository.findById(modelId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment model with id " + modelId + " was not found"));
    }
}
