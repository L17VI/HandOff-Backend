package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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
import java.util.Locale;
import java.util.Objects;

/**
 * Service managing equipment categories dictionary.
 */
@Service
@RequiredArgsConstructor
public class EquipmentCategoryService {

    private static final int MAX_DESCRIPTION_LENGTH = 2000;

    private final EquipmentCategoryRepository categoryRepository;
    private final EquipmentModelRepository equipmentModelRepository;

    @Transactional(readOnly = true)
    public List<EquipmentCategoryDto> getAllCategories() {
        return categoryRepository.findAllByOrderByIdAsc().stream()
                .map(EquipmentCategoryDto::from)
                .toList();
    }

    @Transactional
    public EquipmentCategoryDto createCategory(CreateEquipmentCategoryRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedCode = requireNormalizedCode(request.code());
        String normalizedName = requireNormalizedName(request.name());
        String normalizedDescription = TextNormalizer.normalizeOptionalBounded(
                request.description(), MAX_DESCRIPTION_LENGTH, "Description");

        if (categoryRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException("Equipment category with code '" + normalizedCode + "' already exists");
        }
        if (categoryRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new ConflictException("Equipment category with name '" + normalizedName + "' already exists");
        }

        EquipmentCategoryEntity entity = new EquipmentCategoryEntity();
        entity.setCode(normalizedCode);
        entity.setName(normalizedName);
        entity.setDescription(normalizedDescription);

        try {
            return EquipmentCategoryDto.from(categoryRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Equipment category with the same code or name already exists");
        }
    }

    @Transactional
    public EquipmentCategoryDto updateCategory(Long id, UpdateEquipmentCategoryRequest request) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(request, "request must not be null");

        EquipmentCategoryEntity entity = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment category with id " + id + " was not found"));

        String normalizedCode = requireNormalizedCode(request.code());
        String normalizedName = requireNormalizedName(request.name());
        String normalizedDescription = TextNormalizer.normalizeOptionalBounded(
                request.description(), MAX_DESCRIPTION_LENGTH, "Description");

        if (categoryRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw new ConflictException("Equipment category with code '" + normalizedCode + "' already exists");
        }
        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, id)) {
            throw new ConflictException("Equipment category with name '" + normalizedName + "' already exists");
        }

        entity.setCode(normalizedCode);
        entity.setName(normalizedName);
        entity.setDescription(normalizedDescription);

        try {
            return EquipmentCategoryDto.from(categoryRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Equipment category with the same code or name already exists");
        }
    }

    @Transactional
    public void deleteCategory(Long id) {
        Objects.requireNonNull(id, "id must not be null");

        EquipmentCategoryEntity entity = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Equipment category with id " + id + " was not found"));

        if (equipmentModelRepository.existsByCategoryId(id)) {
            throw new ConflictException(
                    "Equipment category with id " + id + " is used by equipment models and cannot be deleted");
        }

        try {
            categoryRepository.delete(entity);
            categoryRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    "Equipment category with id " + id + " is used by equipment models and cannot be deleted");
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
