package ru.handoff.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.StorageLocationEntity;
import ru.handoff.entity.StorageLocationType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parameterized JPA Criteria specifications for filtering {@link StorageLocationEntity}.
 */
public final class StorageLocationSpecifications {

    private static final char LIKE_ESCAPE_CHAR = '\\';

    private StorageLocationSpecifications() {
    }

    public static Specification<StorageLocationEntity> withFilters(
            StorageLocationType locationType,
            String building,
            String room
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (locationType != null) {
                predicates.add(cb.equal(root.get("locationType"), locationType));
            }
            addContainsFilter(predicates, cb, root.get("building"), building);
            addContainsFilter(predicates, cb, root.get("room"), room);
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static void addContainsFilter(
            List<Predicate> predicates,
            CriteriaBuilder cb,
            Path<String> field,
            String value
    ) {
        if (value != null && !value.isBlank()) {
            predicates.add(cb.like(cb.lower(field), toContainsLikePattern(value), LIKE_ESCAPE_CHAR));
        }
    }

    static String toContainsLikePattern(String raw) {
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        String escaped = lower
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
