package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.StorageLocationDto;
import ru.handoff.dto.StorageLocationRequest;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.StorageLocationRepository;
import ru.handoff.repository.StorageLocationSpecifications;

import java.util.List;
import java.util.Objects;

/**
 * Service managing equipment storage locations and parameterized filtering.
 */
@Service
@RequiredArgsConstructor
public class StorageLocationService {

    private static final Sort ORDER_BY_ID_ASC = Sort.by(Sort.Direction.ASC, "id");

    private final StorageLocationRepository storageLocationRepository;

    @Transactional(readOnly = true)
    public List<StorageLocationDto> getStorageLocations(
            StorageLocationType locationType,
            String building,
            String room
    ) {
        Specification<StorageLocationEntity> spec =
                StorageLocationSpecifications.withFilters(locationType, building, room);
        return storageLocationRepository.findAll(spec, ORDER_BY_ID_ASC).stream()
                .map(StorageLocationDto::from)
                .toList();
    }

    @Transactional
    public StorageLocationDto createStorageLocation(StorageLocationRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        StorageLocationEntity entity = new StorageLocationEntity();
        applyRequest(entity, request);
        return StorageLocationDto.from(storageLocationRepository.save(entity));
    }

    @Transactional
    public StorageLocationDto updateStorageLocation(Long id, StorageLocationRequest request) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");
        StorageLocationEntity entity = storageLocationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Storage location with id " + id + " was not found"));
        applyRequest(entity, request);
        return StorageLocationDto.from(storageLocationRepository.save(entity));
    }

    private static void applyRequest(StorageLocationEntity entity, StorageLocationRequest request) {
        if (request.locationType() == null) {
            throw new BadRequestException("Location type must not be null");
        }
        String normalizedRoom = TextNormalizer.normalizeOptional(request.room());
        if (normalizedRoom == null) {
            throw new BadRequestException("Room must not be blank");
        }
        if (normalizedRoom.length() > 100) {
            throw new BadRequestException("Room must not exceed 100 characters");
        }

        String building = normalizeBounded(request.building(), 150, "Building");
        String sector = normalizeBounded(request.sector(), 100, "Sector");
        String boxNumber = normalizeBounded(request.boxNumber(), 100, "Box number");

        entity.setLocationType(request.locationType());
        entity.setBuilding(building);
        entity.setRoom(normalizedRoom);
        entity.setSector(sector);
        entity.setBoxNumber(boxNumber);
        entity.setNotes(TextNormalizer.normalizeOptional(request.notes()));
    }

    private static String normalizeBounded(String raw, int maxLength, String fieldName) {
        String normalized = TextNormalizer.normalizeOptional(raw);
        if (normalized != null && normalized.length() > maxLength) {
            throw new BadRequestException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }
}
