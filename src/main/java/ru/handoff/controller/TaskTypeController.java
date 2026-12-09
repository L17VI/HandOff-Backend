package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.TaskTypeDto;
import ru.handoff.service.TaskTypeService;

import java.util.List;

/**
 * Endpoints for task types dictionary.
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
}
