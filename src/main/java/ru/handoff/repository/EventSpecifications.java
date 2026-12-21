package ru.handoff.repository;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.EventType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Parameterized JPA Criteria specifications for filtering {@link EventEntity}.
 */
public final class EventSpecifications {

    private EventSpecifications() {
    }

    public static Specification<EventEntity> withFilters(
            Instant dateFrom,
            Instant dateTo,
            EventType eventType,
            boolean includeArchived
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (eventType != null) {
                predicates.add(cb.equal(root.get("eventType"), eventType));
            }
            if (dateFrom != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("endDate"), dateFrom));
            }
            if (dateTo != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startDate"), dateTo));
            }
            if (!includeArchived) {
                predicates.add(cb.isFalse(root.get("isArchived")));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
