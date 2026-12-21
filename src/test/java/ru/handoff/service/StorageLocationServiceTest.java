package ru.handoff.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.dto.StorageLocationDto;
import ru.handoff.dto.StorageLocationRequest;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.StorageLocationRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageLocationServiceTest {

    @Mock
    private StorageLocationRepository storageLocationRepository;

    @Mock
    private EquipmentUnitRepository equipmentUnitRepository;

    private StorageLocationService service;

    @BeforeEach
    void setUp() {
        service = new StorageLocationService(storageLocationRepository, equipmentUnitRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getStorageLocationsShouldQueryWithSpecificationAndIdAscSort() {
        StorageLocationEntity entity = new StorageLocationEntity();
        entity.setId(3L);
        entity.setLocationType(StorageLocationType.AUDITORIUM);
        entity.setBuilding("Корпус D");
        entity.setRoom("D401");

        when(storageLocationRepository.findAll(any(Specification.class), eq(Sort.by(Sort.Direction.ASC, "id"))))
                .thenReturn(List.of(entity));

        List<StorageLocationDto> result = service.getStorageLocations(
                StorageLocationType.AUDITORIUM, "Корпус", "D401", false);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().room()).isEqualTo("D401");
        verify(storageLocationRepository).findAll(any(Specification.class), eq(Sort.by(Sort.Direction.ASC, "id")));
    }

    @Test
    void createAndUpdateStorageLocationShouldNormalizeFieldsAndHandleMissingId() {
        when(storageLocationRepository.save(any(StorageLocationEntity.class))).thenAnswer(invocation -> {
            StorageLocationEntity saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(7L);
            }
            return saved;
        });

        StorageLocationDto created = service.createStorageLocation(new StorageLocationRequest(
                StorageLocationType.ADMIN_HOME,
                "   ",
                "  Дом администратора  ",
                " ",
                "",
                "  Примечание  "
        ));

        assertThat(created.id()).isEqualTo(7L);
        assertThat(created.building()).isNull();
        assertThat(created.room()).isEqualTo("Дом администратора");
        assertThat(created.sector()).isNull();
        assertThat(created.boxNumber()).isNull();
        assertThat(created.notes()).isEqualTo("Примечание");

        when(storageLocationRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateStorageLocation(
                999L,
                new StorageLocationRequest(StorageLocationType.AUDITORIUM, "D", "D401", null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThatThrownBy(() -> service.createStorageLocation(
                new StorageLocationRequest(StorageLocationType.AUDITORIUM, "D", "   ", null, null, null)))
                .isInstanceOf(BadRequestException.class);
    }
}
