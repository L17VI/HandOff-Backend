package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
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

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    @Mock
    private EquipmentRecommendationRepository recommendationRepository;

    @Mock
    private EquipmentCategoryRepository equipmentCategoryRepository;

    @Mock
    private EquipmentModelRepository equipmentModelRepository;

    private RecommendationService service;

    @BeforeEach
    void setUp() {
        service = new RecommendationService(
                recommendationRepository,
                equipmentCategoryRepository,
                equipmentModelRepository
        );
    }

    @Test
    void createShouldSupportCategoryAndModelSourcesWithDefaultMandatoryHintAndNormalizedNote() {
        EquipmentCategoryEntity category = new EquipmentCategoryEntity();
        category.setId(1L);
        EquipmentModelEntity sourceModel = model(12L, "Проектор");
        EquipmentModelEntity recommended = model(45L, "Кабель HDMI 5м");

        when(equipmentModelRepository.findById(45L)).thenReturn(Optional.of(recommended));
        when(equipmentCategoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(recommendationRepository.existsBySourceCategoryIdAndRecommendedModelId(1L, 45L)).thenReturn(false);
        when(recommendationRepository.saveAndFlush(any(EquipmentRecommendationEntity.class))).thenAnswer(inv -> {
            EquipmentRecommendationEntity entity = inv.getArgument(0);
            entity.setId(100L);
            entity.setCreatedAt(Instant.parse("2026-12-12T10:00:00Z"));
            return entity;
        });

        EquipmentRecommendationDto byCategory = service.createRecommendation(
                new CreateRecommendationRequest(1L, null, 45L, 2, null, "   "));

        assertThat(byCategory.id()).isEqualTo(100L);
        assertThat(byCategory.sourceType()).isEqualTo(RecommendationSourceType.CATEGORY);
        assertThat(byCategory.sourceCategoryId()).isEqualTo(1L);
        assertThat(byCategory.sourceModelId()).isNull();
        assertThat(byCategory.recommendedModelId()).isEqualTo(45L);
        assertThat(byCategory.recommendedModelName()).isEqualTo("Кабель HDMI 5м");
        assertThat(byCategory.recommendedQuantity()).isEqualTo(2);
        assertThat(byCategory.isMandatoryHint()).isFalse();
        assertThat(byCategory.note()).isNull();

        when(equipmentModelRepository.findById(12L)).thenReturn(Optional.of(sourceModel));
        when(recommendationRepository.existsBySourceModelIdAndRecommendedModelId(12L, 45L)).thenReturn(false);

        EquipmentRecommendationDto byModel = service.createRecommendation(
                new CreateRecommendationRequest(null, 12L, 45L, 1, true, "  Для подключения  "));

        assertThat(byModel.sourceType()).isEqualTo(RecommendationSourceType.MODEL);
        assertThat(byModel.sourceCategoryId()).isNull();
        assertThat(byModel.sourceModelId()).isEqualTo(12L);
        assertThat(byModel.isMandatoryHint()).isTrue();
        assertThat(byModel.note()).isEqualTo("Для подключения");
    }

    @Test
    void shouldRejectInvalidXorSelfReferenceMissingTargetsAndDuplicates() {
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(null, null, 45L, 1, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(1L, 12L, 45L, 1, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(0L, null, 45L, 1, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(null, -1L, 45L, 1, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(1L, null, 0L, 1, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(1L, null, 45L, 0, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(null, 12L, 12L, 1, false, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(1L, null, 45L, 1, false, "N".repeat(256))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(recommendationRepository, equipmentCategoryRepository, equipmentModelRepository);

        when(equipmentModelRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(1L, null, 999L, 1, false, null)))
                .isInstanceOf(ResourceNotFoundException.class);

        EquipmentModelEntity recommended = model(45L, "Кабель");
        when(equipmentModelRepository.findById(45L)).thenReturn(Optional.of(recommended));
        when(equipmentCategoryRepository.findById(888L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(888L, null, 45L, 1, false, null)))
                .isInstanceOf(ResourceNotFoundException.class);

        when(equipmentModelRepository.findById(777L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(null, 777L, 45L, 1, false, null)))
                .isInstanceOf(ResourceNotFoundException.class);

        EquipmentCategoryEntity cat = new EquipmentCategoryEntity();
        cat.setId(1L);
        when(equipmentCategoryRepository.findById(1L)).thenReturn(Optional.of(cat));
        when(recommendationRepository.existsBySourceCategoryIdAndRecommendedModelId(1L, 45L)).thenReturn(true);
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(1L, null, 45L, 1, false, null)))
                .isInstanceOf(ConflictException.class);

        when(equipmentModelRepository.findById(12L)).thenReturn(Optional.of(model(12L, "Проектор")));
        when(recommendationRepository.existsBySourceModelIdAndRecommendedModelId(12L, 45L)).thenReturn(false);
        when(recommendationRepository.saveAndFlush(any(EquipmentRecommendationEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"));
        assertThatThrownBy(() -> service.createRecommendation(
                new CreateRecommendationRequest(null, 12L, 45L, 1, false, null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void deleteShouldRemoveExistingAndThrow404WhenMissing() {
        EquipmentRecommendationEntity entity = new EquipmentRecommendationEntity();
        entity.setId(5L);
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(entity));
        when(recommendationRepository.findById(999L)).thenReturn(Optional.empty());

        service.deleteRecommendation(5L);
        verify(recommendationRepository).delete(entity);
        verify(recommendationRepository).flush();

        assertThatThrownBy(() -> service.deleteRecommendation(999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getRecommendationsShouldForwardFilterFlagsAndRejectInvalidOrIncompatibleParams() {
        EquipmentCategoryEntity cat = new EquipmentCategoryEntity();
        cat.setId(2L);
        EquipmentModelEntity sourceModel = model(10L, "Проектор");
        EquipmentModelEntity recommended = model(20L, "Кабель HDMI");

        EquipmentRecommendationEntity catRec = new EquipmentRecommendationEntity();
        catRec.setId(1L);
        catRec.setSourceCategory(cat);
        catRec.setRecommendedModel(recommended);
        catRec.setRecommendedQuantity(2);
        catRec.setMandatoryHint(true);
        catRec.setNote("К категории");
        catRec.setCreatedAt(Instant.parse("2026-12-12T10:00:00Z"));

        EquipmentRecommendationEntity modelRec = new EquipmentRecommendationEntity();
        modelRec.setId(2L);
        modelRec.setSourceModel(sourceModel);
        modelRec.setRecommendedModel(recommended);
        modelRec.setRecommendedQuantity(1);
        modelRec.setMandatoryHint(false);
        modelRec.setCreatedAt(Instant.parse("2026-12-12T10:05:00Z"));

        when(recommendationRepository.findAllFilteredWithDetails(false, false, null, null, null))
                .thenReturn(List.of(catRec, modelRec));
        when(recommendationRepository.findAllFilteredWithDetails(true, false, 2L, null, 20L))
                .thenReturn(List.of(catRec));
        when(recommendationRepository.findAllFilteredWithDetails(false, true, null, 10L, null))
                .thenReturn(List.of(modelRec));

        List<EquipmentRecommendationDto> all = service.getRecommendations(null, null, null, null);
        assertThat(all).hasSize(2);
        assertThat(all.get(0).sourceType()).isEqualTo(RecommendationSourceType.CATEGORY);
        assertThat(all.get(0).isMandatoryHint()).isTrue();
        assertThat(all.get(1).sourceType()).isEqualTo(RecommendationSourceType.MODEL);
        assertThat(all.get(1).isMandatoryHint()).isFalse();

        List<EquipmentRecommendationDto> byCategory =
                service.getRecommendations(RecommendationSourceType.CATEGORY, 2L, null, 20L);
        assertThat(byCategory).hasSize(1);
        assertThat(byCategory.get(0).id()).isEqualTo(1L);

        List<EquipmentRecommendationDto> byModel =
                service.getRecommendations(RecommendationSourceType.MODEL, null, 10L, null);
        assertThat(byModel).hasSize(1);
        assertThat(byModel.get(0).id()).isEqualTo(2L);

        // Non-positive IDs
        assertThatThrownBy(() -> service.getRecommendations(null, 0L, null, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRecommendations(null, null, -5L, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRecommendations(null, null, null, 0L))
                .isInstanceOf(BadRequestException.class);

        // Incompatible filters
        assertThatThrownBy(() -> service.getRecommendations(null, 1L, 2L, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRecommendations(RecommendationSourceType.CATEGORY, null, 2L, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.getRecommendations(RecommendationSourceType.MODEL, 1L, null, null))
                .isInstanceOf(BadRequestException.class);
    }

    private static EquipmentModelEntity model(Long id, String name) {
        EquipmentModelEntity entity = new EquipmentModelEntity();
        entity.setId(id);
        entity.setName(name);
        return entity;
    }
}
