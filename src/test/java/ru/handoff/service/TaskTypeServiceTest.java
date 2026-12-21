package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import ru.handoff.dto.CreateTaskTypeRequest;
import ru.handoff.dto.TaskTypeDto;
import ru.handoff.dto.UpdateTaskTypeRequest;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.RequestRepository;
import ru.handoff.repository.TaskTypeRepository;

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
class TaskTypeServiceTest {

    @Mock
    private TaskTypeRepository taskTypeRepository;

    @Mock
    private EquipmentModelRepository equipmentModelRepository;

    @Mock
    private RequestRepository requestRepository;

    private TaskTypeService service;

    @BeforeEach
    void setUp() {
        service = new TaskTypeService(taskTypeRepository, equipmentModelRepository, requestRepository);
    }

    @Test
    void getAllTaskTypesShouldReturnOrderedDtos() {
        TaskTypeEntity exhibition = taskType(1L, "EXHIBITION", "Выставка", "Выставки и экспозиции");

        when(taskTypeRepository.findAllByOrderByIdAsc()).thenReturn(List.of(exhibition));

        assertThat(service.getAllTaskTypes()).containsExactly(
                new TaskTypeDto(1L, "EXHIBITION", "Выставка", "Выставки и экспозиции")
        );
    }

    @Test
    void createTaskTypeShouldNormalizeHandleConflictsAndValidateBounds() {
        when(taskTypeRepository.existsByCodeIgnoreCase("WORKSHOP")).thenReturn(false);
        when(taskTypeRepository.existsByNameIgnoreCase("Воркшоп")).thenReturn(false);
        when(taskTypeRepository.saveAndFlush(any(TaskTypeEntity.class))).thenAnswer(inv -> {
            TaskTypeEntity entity = inv.getArgument(0);
            entity.setId(15L);
            return entity;
        });

        TaskTypeDto created = service.createTaskType(
                new CreateTaskTypeRequest("  workshop ", "  Воркшоп  ", "   "));

        ArgumentCaptor<TaskTypeEntity> captor = ArgumentCaptor.forClass(TaskTypeEntity.class);
        verify(taskTypeRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getCode()).isEqualTo("WORKSHOP");
        assertThat(captor.getValue().getName()).isEqualTo("Воркшоп");
        assertThat(captor.getValue().getDescription()).isNull();
        assertThat(created).isEqualTo(new TaskTypeDto(15L, "WORKSHOP", "Воркшоп", null));

        // Duplicate code
        when(taskTypeRepository.existsByCodeIgnoreCase("EXHIBITION")).thenReturn(true);
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("exhibition", "Новое имя", null)))
                .isInstanceOf(ConflictException.class);

        // Duplicate name
        when(taskTypeRepository.existsByCodeIgnoreCase("NEW_TT")).thenReturn(false);
        when(taskTypeRepository.existsByNameIgnoreCase("Выставка")).thenReturn(true);
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("new_tt", "Выставка", null)))
                .isInstanceOf(ConflictException.class);

        // DB constraint violation
        when(taskTypeRepository.existsByNameIgnoreCase("Уникальное")).thenReturn(false);
        when(taskTypeRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("new_tt", "Уникальное", null)))
                .isInstanceOf(ConflictException.class);

        // Invalid fields
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("   ", "Name", null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("C".repeat(51), "Name", null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("VALID", "   ", null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("VALID", "N".repeat(101), null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createTaskType(
                new CreateTaskTypeRequest("VALID", "Name", "D".repeat(2001))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateTaskTypeShouldNormalizeAllowSelfIdentityAndHandleConflictsAnd404() {
        TaskTypeEntity existing = taskType(4L, "WORKSHOP", "Воркшоп", "Старое");
        when(taskTypeRepository.findById(4L)).thenReturn(Optional.of(existing));
        when(taskTypeRepository.existsByCodeIgnoreCaseAndIdNot("LECTURE", 4L)).thenReturn(false);
        when(taskTypeRepository.existsByNameIgnoreCaseAndIdNot("Лекция", 4L)).thenReturn(false);
        when(taskTypeRepository.saveAndFlush(any(TaskTypeEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        TaskTypeDto updated = service.updateTaskType(
                4L,
                new UpdateTaskTypeRequest("  lecture ", "  Лекция ", "  Описание  "));
        assertThat(updated).isEqualTo(new TaskTypeDto(4L, "LECTURE", "Лекция", "Описание"));

        // Duplicate code of another task type
        when(taskTypeRepository.existsByCodeIgnoreCaseAndIdNot("DEFENSE", 4L)).thenReturn(true);
        assertThatThrownBy(() -> service.updateTaskType(
                4L,
                new UpdateTaskTypeRequest("defense", "Лекция", null)))
                .isInstanceOf(ConflictException.class);

        // Duplicate name of another task type
        when(taskTypeRepository.existsByCodeIgnoreCaseAndIdNot("LECTURE", 4L)).thenReturn(false);
        when(taskTypeRepository.existsByNameIgnoreCaseAndIdNot("Защита", 4L)).thenReturn(true);
        assertThatThrownBy(() -> service.updateTaskType(
                4L,
                new UpdateTaskTypeRequest("lecture", "Защита", null)))
                .isInstanceOf(ConflictException.class);

        // Concurrent DB constraint violation
        when(taskTypeRepository.existsByNameIgnoreCaseAndIdNot("Уникальная", 4L)).thenReturn(false);
        when(taskTypeRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        assertThatThrownBy(() -> service.updateTaskType(
                4L,
                new UpdateTaskTypeRequest("lecture", "Уникальная", null)))
                .isInstanceOf(ConflictException.class);

        // Missing id -> 404
        when(taskTypeRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateTaskType(
                999L,
                new UpdateTaskTypeRequest("CODE", "Name", null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteTaskTypeShouldCheckModelsAndRequestsHandleConstraintViolationAnd404() {
        TaskTypeEntity free = taskType(10L, "FREE", "Свободный", null);
        when(taskTypeRepository.findById(10L)).thenReturn(Optional.of(free));
        when(equipmentModelRepository.existsByAllowedTaskTypesId(10L)).thenReturn(false);
        when(requestRepository.existsByTaskTypeId(10L)).thenReturn(false);

        service.deleteTaskType(10L);
        verify(taskTypeRepository).delete(free);
        verify(taskTypeRepository).flush();

        // Used by equipment model
        TaskTypeEntity usedByModel = taskType(11L, "USED_MODEL", "Для моделей", null);
        when(taskTypeRepository.findById(11L)).thenReturn(Optional.of(usedByModel));
        when(equipmentModelRepository.existsByAllowedTaskTypesId(11L)).thenReturn(true);
        assertThatThrownBy(() -> service.deleteTaskType(11L))
                .isInstanceOf(ConflictException.class);
        verify(taskTypeRepository, never()).delete(usedByModel);

        // Used by request
        TaskTypeEntity usedByRequest = taskType(12L, "USED_REQ", "Для заявок", null);
        when(taskTypeRepository.findById(12L)).thenReturn(Optional.of(usedByRequest));
        when(equipmentModelRepository.existsByAllowedTaskTypesId(12L)).thenReturn(false);
        when(requestRepository.existsByTaskTypeId(12L)).thenReturn(true);
        assertThatThrownBy(() -> service.deleteTaskType(12L))
                .isInstanceOf(ConflictException.class);
        verify(taskTypeRepository, never()).delete(usedByRequest);

        // Concurrent FK violation on flush
        TaskTypeEntity raced = taskType(13L, "RACED", "Конкурентный", null);
        when(taskTypeRepository.findById(13L)).thenReturn(Optional.of(raced));
        when(equipmentModelRepository.existsByAllowedTaskTypesId(13L)).thenReturn(false);
        when(requestRepository.existsByTaskTypeId(13L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("fk")).when(taskTypeRepository).flush();
        assertThatThrownBy(() -> service.deleteTaskType(13L))
                .isInstanceOf(ConflictException.class);

        // Missing id -> 404
        when(taskTypeRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteTaskType(999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static TaskTypeEntity taskType(Long id, String code, String name, String description) {
        TaskTypeEntity entity = new TaskTypeEntity();
        entity.setId(id);
        entity.setCode(code);
        entity.setName(name);
        entity.setDescription(description);
        return entity;
    }
}
