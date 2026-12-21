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
import ru.handoff.dto.UpdateEquipmentCategoryRequest;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.EquipmentCategoryRepository;
import ru.handoff.repository.EquipmentModelRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EquipmentCategoryServiceTest {

    @Mock
    private EquipmentCategoryRepository categoryRepository;

    @Mock
    private EquipmentModelRepository equipmentModelRepository;

    private EquipmentCategoryService service;

    @BeforeEach
    void setUp() {
        service = new EquipmentCategoryService(categoryRepository, equipmentModelRepository);
    }

    @Test
    void getAllCategoriesShouldMapOrderedEntities() {
        EquipmentCategoryEntity entity = category(1L, "PROJECTOR", "Проекторы", "Проекционное оборудование");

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

        assertThatThrownBy(() -> service.createCategory(
                new CreateEquipmentCategoryRequest("VALID", "Valid Name", "D".repeat(2001))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateCategoryShouldNormalizeFieldsAllowKeepingOwnIdentityAndHandleConflictsAnd404() {
        EquipmentCategoryEntity existing = category(5L, "AUDIO", "Аудио", "Старое описание");
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(categoryRepository.existsByCodeIgnoreCaseAndIdNot("AUDIO_NEW", 5L)).thenReturn(false);
        when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Аудиотехника", 5L)).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(EquipmentCategoryEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        EquipmentCategoryDto updated = service.updateCategory(
                5L,
                new UpdateEquipmentCategoryRequest("  audio_new ", "  Аудиотехника ", "  Новое описание  ")
        );

        assertThat(updated).isEqualTo(
                new EquipmentCategoryDto(5L, "AUDIO_NEW", "Аудиотехника", "Новое описание"));

        // Keeping own code/name with blank description -> null
        when(categoryRepository.existsByCodeIgnoreCaseAndIdNot("AUDIO_NEW", 5L)).thenReturn(false);
        when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Аудиотехника", 5L)).thenReturn(false);
        EquipmentCategoryDto selfUpdated = service.updateCategory(
                5L,
                new UpdateEquipmentCategoryRequest("audio_new", "Аудиотехника", "   ")
        );
        assertThat(selfUpdated.description()).isNull();

        // Duplicate code of another record
        when(categoryRepository.existsByCodeIgnoreCaseAndIdNot("PROJECTOR", 5L)).thenReturn(true);
        assertThatThrownBy(() -> service.updateCategory(
                5L,
                new UpdateEquipmentCategoryRequest("projector", "Аудиотехника", null)))
                .isInstanceOf(ConflictException.class);

        // Duplicate name of another record
        when(categoryRepository.existsByCodeIgnoreCaseAndIdNot("AUDIO_NEW", 5L)).thenReturn(false);
        when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Проекторы", 5L)).thenReturn(true);
        assertThatThrownBy(() -> service.updateCategory(
                5L,
                new UpdateEquipmentCategoryRequest("audio_new", "Проекторы", null)))
                .isInstanceOf(ConflictException.class);

        // Concurrent DB constraint violation
        when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Уникальная", 5L)).thenReturn(false);
        when(categoryRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        assertThatThrownBy(() -> service.updateCategory(
                5L,
                new UpdateEquipmentCategoryRequest("audio_new", "Уникальная", null)))
                .isInstanceOf(ConflictException.class);

        // Oversized description
        assertThatThrownBy(() -> service.updateCategory(
                5L,
                new UpdateEquipmentCategoryRequest("audio_new", "Аудио", "D".repeat(2001))))
                .isInstanceOf(BadRequestException.class);

        // Missing id -> 404
        when(categoryRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateCategory(
                999L,
                new UpdateEquipmentCategoryRequest("CODE", "Name", null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteCategoryShouldCheckModelUsageHandleConstraintViolationAnd404() {
        EquipmentCategoryEntity unused = category(7L, "UNUSED", "Неиспользуемая", null);
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(unused));
        when(equipmentModelRepository.existsByCategoryId(7L)).thenReturn(false);

        service.deleteCategory(7L);
        verify(categoryRepository).delete(unused);
        verify(categoryRepository).flush();

        // Used by equipment model -> 409
        EquipmentCategoryEntity used = category(8L, "USED", "Используемая", null);
        when(categoryRepository.findById(8L)).thenReturn(Optional.of(used));
        when(equipmentModelRepository.existsByCategoryId(8L)).thenReturn(true);
        assertThatThrownBy(() -> service.deleteCategory(8L))
                .isInstanceOf(ConflictException.class);
        verify(categoryRepository, never()).delete(used);

        // Concurrent FK violation on flush -> 409
        EquipmentCategoryEntity raced = category(9L, "RACED", "Конкурентная", null);
        when(categoryRepository.findById(9L)).thenReturn(Optional.of(raced));
        when(equipmentModelRepository.existsByCategoryId(9L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("fk")).when(categoryRepository).flush();
        assertThatThrownBy(() -> service.deleteCategory(9L))
                .isInstanceOf(ConflictException.class);

        // Missing id -> 404
        when(categoryRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteCategory(999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static EquipmentCategoryEntity category(Long id, String code, String name, String description) {
        EquipmentCategoryEntity entity = new EquipmentCategoryEntity();
        entity.setId(id);
        entity.setCode(code);
        entity.setName(name);
        entity.setDescription(description);
        return entity;
    }
}
