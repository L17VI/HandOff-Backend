package ru.handoff.repository;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parameterized JPA Criteria specifications for filtering {@link UserEntity}.
 */
public final class UserSpecifications {

    private UserSpecifications() {
    }

    public static Specification<UserEntity> withFilters(
            RoleCode role,
            Boolean isTrusted,
            Boolean isActive,
            String search,
            Instant now
    ) {
        Objects.requireNonNull(now, "now must not be null");
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (isTrusted != null) {
                predicates.add(cb.equal(root.get("isTrusted"), isTrusted));
            }
            if (isActive != null) {
                predicates.add(cb.equal(root.get("isActive"), isActive));
            }
            if (role != null) {
                Subquery<Long> roleSubquery = query.subquery(Long.class);
                Root<UserRoleEntity> ur = roleSubquery.from(UserRoleEntity.class);
                roleSubquery.select(cb.literal(1L));
                roleSubquery.where(
                        cb.equal(ur.get("user"), root),
                        cb.equal(ur.get("role").get("code"), role),
                        cb.lessThanOrEqualTo(ur.get("validFrom"), now),
                        cb.or(
                                cb.isNull(ur.get("validUntil")),
                                cb.greaterThanOrEqualTo(ur.get("validUntil"), now)
                        )
                );
                predicates.add(cb.exists(roleSubquery));
            }
            if (search != null && !search.isBlank()) {
                predicates.add(cb.or(
                        SpecificationSupport.containsIgnoreCase(cb, root.get("fullName"), search),
                        SpecificationSupport.containsIgnoreCase(cb, root.get("email"), search),
                        SpecificationSupport.containsIgnoreCase(cb, root.get("phoneOrTelegram"), search)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
