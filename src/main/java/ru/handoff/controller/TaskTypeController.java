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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.CreateTaskTypeRequest;
import ru.handoff.dto.TaskTypeDto;
import ru.handoff.dto.UpdateTaskTypeRequest;
import ru.handoff.service.TaskTypeService;

import java.util.List;

/**
 * Endpoints for task types dictionary management.
 */
@RestController
@RequestMapping("/api/v1/task-types")
@RequiredArgsConstructor
@Tag(name = "Task Types", description = "Справочник типов задач")
public class TaskTypeController {

    private final TaskTypeService taskTypeService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить список типов задач",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<TaskTypeDto> getTaskTypes() {
        return taskTypeService.getAllTaskTypes();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Создать тип задачи",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public TaskTypeDto createTaskType(@Valid @RequestBody CreateTaskTypeRequest request) {
        return taskTypeService.createTaskType(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Обновить тип задачи",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public TaskTypeDto updateTaskType(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTaskTypeRequest request
    ) {
        return taskTypeService.updateTaskType(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Удалить тип задачи",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public void deleteTaskType(@PathVariable Long id) {
        taskTypeService.deleteTaskType(id);
    }
}
