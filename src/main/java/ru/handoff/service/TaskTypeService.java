package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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
import java.util.Locale;
import java.util.Objects;

/**
 * Service managing task types dictionary.
 */
@Service
@RequiredArgsConstructor
public class TaskTypeService {

    private static final int MAX_DESCRIPTION_LENGTH = 2000;

    private final TaskTypeRepository taskTypeRepository;
    private final EquipmentModelRepository equipmentModelRepository;
    private final RequestRepository requestRepository;

    @Transactional(readOnly = true)
    public List<TaskTypeDto> getAllTaskTypes() {
        return taskTypeRepository.findAllByOrderByIdAsc().stream()
                .map(TaskTypeDto::from)
                .toList();
    }

    @Transactional
    public TaskTypeDto createTaskType(CreateTaskTypeRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedCode = requireNormalizedCode(request.code());
        String normalizedName = requireNormalizedName(request.name());
        String normalizedDescription = TextNormalizer.normalizeOptionalBounded(
                request.description(), MAX_DESCRIPTION_LENGTH, "Description");

        if (taskTypeRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException("Task type with code '" + normalizedCode + "' already exists");
        }
        if (taskTypeRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new ConflictException("Task type with name '" + normalizedName + "' already exists");
        }

        TaskTypeEntity entity = new TaskTypeEntity();
        entity.setCode(normalizedCode);
        entity.setName(normalizedName);
        entity.setDescription(normalizedDescription);

        try {
            return TaskTypeDto.from(taskTypeRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Task type with the same code or name already exists");
        }
    }

    @Transactional
    public TaskTypeDto updateTaskType(Long id, UpdateTaskTypeRequest request) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        TaskTypeEntity entity = taskTypeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task type with id " + id + " was not found"));

        String normalizedCode = requireNormalizedCode(request.code());
        String normalizedName = requireNormalizedName(request.name());
        String normalizedDescription = TextNormalizer.normalizeOptionalBounded(
                request.description(), MAX_DESCRIPTION_LENGTH, "Description");

        if (taskTypeRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw new ConflictException("Task type with code '" + normalizedCode + "' already exists");
        }
        if (taskTypeRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, id)) {
            throw new ConflictException("Task type with name '" + normalizedName + "' already exists");
        }

        entity.setCode(normalizedCode);
        entity.setName(normalizedName);
        entity.setDescription(normalizedDescription);

        try {
            return TaskTypeDto.from(taskTypeRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Task type with the same code or name already exists");
        }
    }

    @Transactional
    public void deleteTaskType(Long id) {
        Objects.requireNonNull(id, "id must not be null");

        TaskTypeEntity entity = taskTypeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task type with id " + id + " was not found"));

        if (equipmentModelRepository.existsByAllowedTaskTypesId(id)) {
            throw new ConflictException(
                    "Task type with id " + id + " is used by equipment models and cannot be deleted");
        }
        if (requestRepository.existsByTaskTypeId(id)) {
            throw new ConflictException(
                    "Task type with id " + id + " is used by requests and cannot be deleted");
        }

        try {
            taskTypeRepository.delete(entity);
            taskTypeRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    "Task type with id " + id + " is in use and cannot be deleted");
        }
    }

    private static String requireNormalizedCode(String rawCode) {
        String trimmed = TextNormalizer.normalizeOptional(rawCode);
        if (trimmed == null) {
            throw new BadRequestException("Code must not be blank");
        }
        String normalized = trimmed.toUpperCase(Locale.ROOT);
        if (normalized.length() > 50) {
            throw new BadRequestException("Code must not exceed 50 characters");
        }
        return normalized;
    }

    private static String requireNormalizedName(String rawName) {
        String trimmed = TextNormalizer.normalizeOptional(rawName);
        if (trimmed == null) {
            throw new BadRequestException("Name must not be blank");
        }
        if (trimmed.length() > 100) {
            throw new BadRequestException("Name must not exceed 100 characters");
        }
        return trimmed;
    }
}
