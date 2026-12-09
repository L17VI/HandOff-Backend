package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.TaskTypeDto;
import ru.handoff.entity.TaskTypeEntity;
import ru.handoff.repository.TaskTypeRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskTypeServiceTest {

    @Mock
    private TaskTypeRepository taskTypeRepository;

    private TaskTypeService service;

    @BeforeEach
    void setUp() {
        service = new TaskTypeService(taskTypeRepository);
    }

    @Test
    void getAllTaskTypesShouldReturnOrderedDtos() {
        TaskTypeEntity exhibition = new TaskTypeEntity();
        exhibition.setId(1L);
        exhibition.setCode("EXHIBITION");
        exhibition.setName("Выставка");
        exhibition.setDescription("Выставки и экспозиции");

        when(taskTypeRepository.findAllByOrderByIdAsc()).thenReturn(List.of(exhibition));

        assertThat(service.getAllTaskTypes()).containsExactly(
                new TaskTypeDto(1L, "EXHIBITION", "Выставка", "Выставки и экспозиции")
        );
    }
}
