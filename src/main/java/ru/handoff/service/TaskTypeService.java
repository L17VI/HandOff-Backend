package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.TaskTypeDto;
import ru.handoff.repository.TaskTypeRepository;

import java.util.List;

/**
 * Service providing task types dictionary.
 */
@Service
@RequiredArgsConstructor
public class TaskTypeService {

    private final TaskTypeRepository taskTypeRepository;

    @Transactional(readOnly = true)
    public List<TaskTypeDto> getAllTaskTypes() {
        return taskTypeRepository.findAllByOrderByIdAsc().stream()
                .map(TaskTypeDto::from)
                .toList();
    }
}
