package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.handoff.dto.CreateEquipmentCategoryRequest;
import ru.handoff.dto.EquipmentCategoryDto;
import ru.handoff.entity.EquipmentCategoryEntity;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.ConflictException;
import ru.handoff.repository.EquipmentCategoryRepository;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Service managing equipment categories dictionary.
 */
@Service
@RequiredArgsConstructor
public class EquipmentCategoryService {

    private final EquipmentCategoryRepository categoryRepository;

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

        if (categoryRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException("Equipment category with code '" + normalizedCode + "' already exists");
        }
        if (categoryRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new ConflictException("Equipment category with name '" + normalizedName + "' already exists");
        }

        EquipmentCategoryEntity entity = new EquipmentCategoryEntity();
        entity.setCode(normalizedCode);
        entity.setName(normalizedName);
        entity.setDescription(TextNormalizer.normalizeOptional(request.description()));

        try {
            return EquipmentCategoryDto.from(categoryRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Equipment category with the same code or name already exists");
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
