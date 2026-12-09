package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import ru.handoff.dto.CreateEquipmentCategoryRequest;
import ru.handoff.dto.EquipmentCategoryDto;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.repository.EquipmentCategoryRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EquipmentCategoryServiceTest {

    @Mock
    private EquipmentCategoryRepository categoryRepository;

    private EquipmentCategoryService service;

    @BeforeEach
    void setUp() {
        service = new EquipmentCategoryService(categoryRepository);
    }

    @Test
    void getAllCategoriesShouldMapOrderedEntities() {
        EquipmentCategoryEntity entity = new EquipmentCategoryEntity();
        entity.setId(1L);
        entity.setCode("PROJECTOR");
        entity.setName("Проекторы");
        entity.setDescription("Проекционное оборудование");

        when(categoryRepository.findAllByOrderByIdAsc()).thenReturn(List.of(entity));

        List<EquipmentCategoryDto> result = service.getAllCategories();

        assertThat(result).containsExactly(
                new EquipmentCategoryDto(1L, "PROJECTOR", "Проекторы", "Проекционное оборудование")
        );
    }

    @Test
    void createCategoryShouldNormalizeFieldsAndConvertBlankDescriptionToNull() {
        when(categoryRepository.existsByCodeIgnoreCase("AUDIO_LAB")).thenReturn(false);
        when(categoryRepository.existsByNameIgnoreCase("Аудиотехника")).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(EquipmentCategoryEntity.class))).thenAnswer(invocation -> {
            EquipmentCategoryEntity saved = invocation.getArgument(0);
            saved.setId(10L);
            return saved;
        });

        EquipmentCategoryDto created = service.createCategory(
                new CreateEquipmentCategoryRequest("  audio_lab ", "  Аудиотехника  ", "   ")
        );

        ArgumentCaptor<EquipmentCategoryEntity> captor = ArgumentCaptor.forClass(EquipmentCategoryEntity.class);
        verify(categoryRepository).saveAndFlush(captor.capture());

        EquipmentCategoryEntity persisted = captor.getValue();
        assertThat(persisted.getCode()).isEqualTo("AUDIO_LAB");
        assertThat(persisted.getName()).isEqualTo("Аудиотехника");
        assertThat(persisted.getDescription()).isNull();
        assertThat(created).isEqualTo(new EquipmentCategoryDto(10L, "AUDIO_LAB", "Аудиотехника", null));
    }

    @Test
    void createCategoryShouldThrowConflictOnDuplicateCodeNameOrConstraintViolation() {
        when(categoryRepository.existsByCodeIgnoreCase("PROJECTOR")).thenReturn(true);

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("projector", "Новое имя", null)))
                .isInstanceOf(ConflictException.class);

        when(categoryRepository.existsByCodeIgnoreCase("NEW_CODE")).thenReturn(false);
        when(categoryRepository.existsByNameIgnoreCase("Проекторы")).thenReturn(true);

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("new_code", "Проекторы", null)))
                .isInstanceOf(ConflictException.class);

        when(categoryRepository.existsByNameIgnoreCase("Уникальное имя")).thenReturn(false);
        when(categoryRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("unique violation"));

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("new_code", "Уникальное имя", null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void createCategoryShouldRejectBlankOrOversizedFields() {
        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("   ", "Valid Name", null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("A".repeat(51), "Valid Name", null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("VALID", "   ", null)))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("VALID", "N".repeat(101), null)))
                .isInstanceOf(BadRequestException.class);
    }
}
