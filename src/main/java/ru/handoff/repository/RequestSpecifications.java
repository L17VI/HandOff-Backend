package ru.handoff.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.EventEntity;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Parameterized JPA Criteria specifications for role-scoped filtering of {@link RequestEntity}.
 */
public final class RequestSpecifications {

    private RequestSpecifications() {
    }

    /**
     * Role-based visibility scope for {@link RequestEntity}.
     */
    public enum VisibilityMode {
        ALL,
        OWN_ONLY,
        OWN_OR_ASSIGNED_EVENTS
    }

    public static Specification<RequestEntity> withFilters(
            VisibilityMode visibilityMode,
            Long currentUserId,
            Collection<Long> assignedEventIds,
            RequestStatus status,
            Long taskTypeId,
            Long eventId,
            Boolean needsReturnVerification,
            Boolean hasPendingExtension,
            Long modelId,
            Instant dateFrom,
            Instant dateTo
    ) {
        Objects.requireNonNull(visibilityMode, "visibilityMode must not be null");
        Objects.requireNonNull(currentUserId, "currentUserId must not be null");
        Collection<Long> safeEventIds = assignedEventIds == null ? List.of() : assignedEventIds;

        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            Predicate scopePredicate = buildVisibilityPredicate(
                    visibilityMode, currentUserId, safeEventIds, root, cb);
            if (scopePredicate != null) {
                predicates.add(scopePredicate);
            }

            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (taskTypeId != null) {
                predicates.add(cb.equal(root.get("taskType").get("id"), taskTypeId));
            }
            if (eventId != null) {
                predicates.add(cb.equal(root.get("event").get("id"), eventId));
            }
            if (needsReturnVerification != null) {
                if (Boolean.TRUE.equals(needsReturnVerification)) {
                    predicates.add(cb.and(
                            cb.equal(root.get("status"), RequestStatus.RETURNED),
                            cb.isNull(root.get("receivedByUserId"))
                    ));
                } else {
                    predicates.add(cb.or(
                            cb.notEqual(root.get("status"), RequestStatus.RETURNED),
                            cb.isNotNull(root.get("receivedByUserId"))
                    ));
                }
            }
            if (hasPendingExtension != null) {
                predicates.add(cb.equal(root.get("hasPendingExtension"), hasPendingExtension));
            }
            if (modelId != null) {
                Subquery<Long> itemSubquery = query.subquery(Long.class);
                Root<RequestItemEntity> ri = itemSubquery.from(RequestItemEntity.class);
                itemSubquery.select(cb.literal(1L));
                itemSubquery.where(
                        cb.equal(ri.get("request"), root),
                        cb.equal(ri.get("model").get("id"), modelId)
                );
                predicates.add(cb.exists(itemSubquery));
            }
            if (dateFrom != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("endDate"), dateFrom));
            }
            if (dateTo != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startDate"), dateTo));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Predicate buildVisibilityPredicate(
            VisibilityMode visibilityMode,
            Long currentUserId,
            Collection<Long> assignedEventIds,
            Root<RequestEntity> root,
            CriteriaBuilder cb
    ) {
        return switch (visibilityMode) {
            case ALL -> null;
            case OWN_ONLY -> cb.equal(root.get("user").get("id"), currentUserId);
            case OWN_OR_ASSIGNED_EVENTS -> {
                Predicate ownPredicate = cb.equal(root.get("user").get("id"), currentUserId);
                if (assignedEventIds.isEmpty()) {
                    yield ownPredicate;
                }
                Join<RequestEntity, EventEntity> eventJoin = root.join("event", JoinType.LEFT);
                yield cb.or(ownPredicate, eventJoin.get("id").in(assignedEventIds));
            }
        };
    }
}
