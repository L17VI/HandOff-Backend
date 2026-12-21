package ru.handoff.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.OwnerInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Parameterized JPA Criteria specifications for filtering {@link EquipmentUnitEntity}.
 * Reusable by both administrative unit listings and catalog availability calculations.
 */
public final class EquipmentUnitSpecifications {

    private EquipmentUnitSpecifications() {
    }

    public static Specification<EquipmentUnitEntity> withFilters(
            Long modelId,
            ConditionStatus conditionStatus,
            OwnerInfo ownerInfo,
            Long storageLocationId,
            boolean onlyBookable,
            Collection<Long> occupiedUnitIds,
            boolean includeArchived
    ) {
        List<Long> sanitizedOccupiedIds = sanitizeIds(occupiedUnitIds);
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (modelId != null) {
                predicates.add(cb.equal(root.get("model").get("id"), modelId));
            }
            if (conditionStatus != null) {
                predicates.add(cb.equal(root.get("conditionStatus"), conditionStatus));
            }
            if (ownerInfo != null) {
                predicates.add(cb.equal(root.get("ownerInfo"), ownerInfo));
            }
            if (storageLocationId != null) {
                predicates.add(cb.equal(root.get("storageLocation").get("id"), storageLocationId));
            }
            if (!includeArchived) {
                predicates.add(cb.isFalse(root.get("isArchived")));
            }
            if (onlyBookable) {
                addBookablePredicates(predicates, root, cb);
                if (!sanitizedOccupiedIds.isEmpty()) {
                    predicates.add(cb.not(root.get("id").in(sanitizedOccupiedIds)));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    public static Specification<EquipmentUnitEntity> isBookable() {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>(3);
            addBookablePredicates(predicates, root, cb);
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    public static Specification<EquipmentUnitEntity> excludeIds(Collection<Long> unitIds) {
        List<Long> sanitizedIds = sanitizeIds(unitIds);
        return (root, query, cb) -> sanitizedIds.isEmpty()
                ? cb.conjunction()
                : cb.not(root.get("id").in(sanitizedIds));
    }

    private static void addBookablePredicates(
            List<Predicate> predicates,
            Root<EquipmentUnitEntity> root,
            CriteriaBuilder cb
    ) {
        predicates.add(cb.equal(root.get("conditionStatus"), ConditionStatus.WORKING));
        predicates.add(cb.isFalse(root.get("isBookingBlocked")));
        predicates.add(cb.isFalse(root.get("isArchived")));
        predicates.add(cb.isFalse(root.get("model").get("isBookingBlocked")));
        predicates.add(cb.isFalse(root.get("model").get("isArchived")));
    }

    static List<Long> sanitizeIds(Collection<Long> unitIds) {
        if (unitIds == null || unitIds.isEmpty()) {
            return List.of();
        }
        return unitIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }
}
