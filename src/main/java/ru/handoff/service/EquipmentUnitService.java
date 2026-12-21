package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.CreateEquipmentUnitRequest;
import ru.handoff.dto.EquipmentUnitDto;
import ru.handoff.dto.UpdateEquipmentUnitRequest;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.repository.EquipmentModelRepository;
import ru.handoff.repository.EquipmentUnitRepository;
import ru.handoff.repository.RequestItemUnitRepository;
import ru.handoff.repository.StorageLocationRepository;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Service managing physical equipment units, filtered listing with availability window checks,
 * inventory number uniqueness, and decommissioning/blocking controls.
 */
@Service
@RequiredArgsConstructor
public class EquipmentUnitService {

    private static final int MAX_INVENTORY_NUMBER_LENGTH = 100;
    private static final int MAX_SERIAL_NUMBER_LENGTH = 150;
    private static final Sort ORDER_BY_ID_ASC = Sort.by(Sort.Direction.ASC, "id");
    private static final List<RequestStatus> ACTIVE_UNIT_REQUEST_STATUSES = List.of(
            RequestStatus.APPROVED,
            RequestStatus.ISSUED,
            RequestStatus.OVERDUE,
            RequestStatus.DISPUTE
    );

    private final EquipmentUnitRepository equipmentUnitRepository;
    private final EquipmentModelRepository equipmentModelRepository;
    private final StorageLocationRepository storageLocationRepository;
    private final RequestItemUnitRepository requestItemUnitRepository;
    private final EquipmentUnitAvailabilityService availabilityService;

    @Transactional(readOnly = true)
    public List<EquipmentUnitDto> getEquipmentUnits(
            Long modelId,
            ConditionStatus conditionStatus,
            OwnerInfo ownerInfo,
            Long storageLocationId,
            String rawFreeFrom,
            String rawFreeTo,
            boolean includeArchived
    ) {
        Optional<EquipmentUnitAvailabilityService.TimeRange> availabilityWindow =
                availabilityService.parseOptionalAvailabilityWindow(rawFreeFrom, rawFreeTo, "freeFrom", "freeTo");

        Specification<EquipmentUnitEntity> spec = availabilityService.buildUnitFilterSpecification(
                modelId,
                conditionStatus,
                ownerInfo,
                storageLocationId,
                availabilityWindow.orElse(null),
                includeArchived
        );
        return equipmentUnitRepository.findAll(spec, ORDER_BY_ID_ASC).stream()
                .map(EquipmentUnitDto::from)
                .toList();
    }

    @Transactional
    public EquipmentUnitDto createEquipmentUnit(CreateEquipmentUnitRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        NormalizedUnitInput input = normalizeAndValidateCommon(UnitCommand.from(request));
        EquipmentModelEntity model = findModelOrThrow(input.modelId());
        if (model.isArchived()) {
            throw new ConflictException(
                    "Cannot create equipment unit for archived model with id " + model.getId());
        }
        StorageLocationEntity storageLocation = findStorageLocationOrThrow(input.storageLocationId());
        if (storageLocation.isArchived()) {
            throw new ConflictException(
                    "Cannot assign equipment unit to archived storage location with id " + storageLocation.getId());
        }

        if (equipmentUnitRepository.existsByInventoryNumberIgnoreCase(input.inventoryNumber())) {
            throw duplicateInventoryConflict(input.inventoryNumber());
        }

        EquipmentUnitEntity entity = new EquipmentUnitEntity();
        applyNormalizedInput(entity, input, model, storageLocation);
        entity.setBookingBlocked(false);
        entity.setBlockReason(null);

        return saveAndMap(entity, input.inventoryNumber());
    }

    @Transactional
    public EquipmentUnitDto updateEquipmentUnit(Long id, UpdateEquipmentUnitRequest request) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        NormalizedUnitInput input = normalizeAndValidateCommon(UnitCommand.from(request));
        BlockingState blocking = validateAndNormalizeBlocking(request.isBookingBlocked(), request.blockReason());

        EquipmentUnitEntity entity = equipmentUnitRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Equipment unit with id " + id + " was not found"));
        EquipmentModelEntity model = findModelOrThrow(input.modelId());
        if (model.isArchived()) {
            throw new ConflictException(
                    "Cannot assign equipment unit to archived model with id " + model.getId());
        }
        StorageLocationEntity storageLocation = findStorageLocationOrThrow(input.storageLocationId());
        if (storageLocation.isArchived()) {
            throw new ConflictException(
                    "Cannot assign equipment unit to archived storage location with id " + storageLocation.getId());
        }

        if (equipmentUnitRepository.existsByInventoryNumberIgnoreCaseAndIdNot(input.inventoryNumber(), id)) {
            throw duplicateInventoryConflict(input.inventoryNumber());
        }

        applyNormalizedInput(entity, input, model, storageLocation);
        entity.setBookingBlocked(blocking.isBookingBlocked());
        entity.setBlockReason(blocking.blockReason());

        return saveAndMap(entity, input.inventoryNumber());
    }

    @Transactional
    public EquipmentUnitDto archiveEquipmentUnit(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        EquipmentUnitEntity entity = equipmentUnitRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Equipment unit with id " + id + " was not found"));
        if (entity.isArchived()) {
            return EquipmentUnitDto.from(entity);
        }
        if (requestItemUnitRepository.existsByUnitIdAndRequestStatusIn(id, ACTIVE_UNIT_REQUEST_STATUSES)) {
            throw new ConflictException(
                    "Equipment unit with id " + id + " cannot be archived while it is assigned to an active request");
        }
        entity.setArchived(true);
        entity.setArchivedAt(Instant.now());
        return EquipmentUnitDto.from(equipmentUnitRepository.saveAndFlush(entity));
    }

    @Transactional
    public EquipmentUnitDto unarchiveEquipmentUnit(Long id) {
        Objects.requireNonNull(id, "id must not be null");
        EquipmentUnitEntity entity = equipmentUnitRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Equipment unit with id " + id + " was not found"));
        if (!entity.isArchived()) {
            return EquipmentUnitDto.from(entity);
        }
        if (entity.getModel().isArchived()) {
            throw new ConflictException(
                    "Cannot unarchive equipment unit with id " + id + " because its model is archived");
        }
        if (entity.getStorageLocation().isArchived()) {
            throw new ConflictException(
                    "Cannot unarchive equipment unit with id " + id + " because its storage location is archived");
        }
        entity.setArchived(false);
        entity.setArchivedAt(null);
        return EquipmentUnitDto.from(equipmentUnitRepository.saveAndFlush(entity));
    }

    private static NormalizedUnitInput normalizeAndValidateCommon(UnitCommand command) {
        if (command.modelId() == null || command.modelId() <= 0) {
            throw new BadRequestException("modelId must be a positive number");
        }
        String inventoryNumber = TextNormalizer.requireNonBlankBounded(
                command.inventoryNumber(), MAX_INVENTORY_NUMBER_LENGTH, "Inventory number");
        String serialNumber = TextNormalizer.normalizeOptionalBounded(
                command.serialNumber(), MAX_SERIAL_NUMBER_LENGTH, "Serial number");

        if (command.ownerInfo() == null) {
            throw new BadRequestException("ownerInfo must not be null");
        }
        if (command.requiresUniversityPass() == null) {
            throw new BadRequestException("requiresUniversityPass must not be null");
        }
        if (command.conditionStatus() == null) {
            throw new BadRequestException("conditionStatus must not be null");
        }
        String conditionNotes = TextNormalizer.normalizeOptional(command.conditionNotes());

        if (command.storageLocationId() == null || command.storageLocationId() <= 0) {
            throw new BadRequestException("storageLocationId must be a positive number");
        }

        return new NormalizedUnitInput(
                command.modelId(),
                inventoryNumber,
                serialNumber,
                command.ownerInfo(),
                command.requiresUniversityPass(),
                command.conditionStatus(),
                conditionNotes,
                command.storageLocationId()
        );
    }

    private static BlockingState validateAndNormalizeBlocking(Boolean isBookingBlocked, String rawBlockReason) {
        if (isBookingBlocked == null) {
            throw new BadRequestException("isBookingBlocked must not be null");
        }
        if (!isBookingBlocked) {
            return new BlockingState(false, null);
        }
        String normalizedReason = TextNormalizer.normalizeOptional(rawBlockReason);
        if (normalizedReason == null) {
            throw new BadRequestException("blockReason must not be blank when isBookingBlocked is true");
        }
        return new BlockingState(true, normalizedReason);
    }

    private static void applyNormalizedInput(
            EquipmentUnitEntity entity,
            NormalizedUnitInput input,
            EquipmentModelEntity model,
            StorageLocationEntity storageLocation
    ) {
        entity.setModel(model);
        entity.setInventoryNumber(input.inventoryNumber());
        entity.setSerialNumber(input.serialNumber());
        entity.setOwnerInfo(input.ownerInfo());
        entity.setRequiresUniversityPass(input.requiresUniversityPass());
        entity.setConditionStatus(input.conditionStatus());
        entity.setConditionNotes(input.conditionNotes());
        entity.setStorageLocation(storageLocation);
    }

    private EquipmentModelEntity findModelOrThrow(Long modelId) {
        return equipmentModelRepository.findById(modelId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment model with id " + modelId + " was not found"));
    }

    private StorageLocationEntity findStorageLocationOrThrow(Long storageLocationId) {
        return storageLocationRepository.findById(storageLocationId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Storage location with id " + storageLocationId + " was not found"));
    }

    private EquipmentUnitDto saveAndMap(EquipmentUnitEntity entity, String inventoryNumber) {
        try {
            EquipmentUnitEntity saved = equipmentUnitRepository.saveAndFlush(entity);
            return EquipmentUnitDto.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw duplicateInventoryConflict(inventoryNumber);
        }
    }

    private static ConflictException duplicateInventoryConflict(String inventoryNumber) {
        return new ConflictException(
                "Equipment unit with inventory number '" + inventoryNumber + "' already exists");
    }

    private record UnitCommand(
            Long modelId,
            String inventoryNumber,
            String serialNumber,
            OwnerInfo ownerInfo,
            Boolean requiresUniversityPass,
            ConditionStatus conditionStatus,
            String conditionNotes,
            Long storageLocationId
    ) {
        static UnitCommand from(CreateEquipmentUnitRequest req) {
            return new UnitCommand(
                    req.modelId(),
                    req.inventoryNumber(),
                    req.serialNumber(),
                    req.ownerInfo(),
                    req.requiresUniversityPass(),
                    req.conditionStatus(),
                    req.conditionNotes(),
                    req.storageLocationId()
            );
        }

        static UnitCommand from(UpdateEquipmentUnitRequest req) {
            return new UnitCommand(
                    req.modelId(),
                    req.inventoryNumber(),
                    req.serialNumber(),
                    req.ownerInfo(),
                    req.requiresUniversityPass(),
                    req.conditionStatus(),
                    req.conditionNotes(),
                    req.storageLocationId()
            );
        }
    }

    private record NormalizedUnitInput(
            Long modelId,
            String inventoryNumber,
            String serialNumber,
            OwnerInfo ownerInfo,
            boolean requiresUniversityPass,
            ConditionStatus conditionStatus,
            String conditionNotes,
            Long storageLocationId
    ) {
    }

    private record BlockingState(boolean isBookingBlocked, String blockReason) {
    }
}
