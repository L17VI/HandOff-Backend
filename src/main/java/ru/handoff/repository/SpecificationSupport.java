package ru.handoff.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

import java.util.Locale;

/**
 * Shared package-private helpers for parameterized JPA Criteria {@code LIKE} filtering.
 */
final class SpecificationSupport {

    static final char LIKE_ESCAPE_CHAR = '\\';

    private SpecificationSupport() {
    }

    static Predicate containsIgnoreCase(CriteriaBuilder cb, Expression<String> field, String raw) {
        return cb.like(cb.lower(field), toContainsLikePattern(raw), LIKE_ESCAPE_CHAR);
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
