package ru.handoff.entity;

import org.hibernate.proxy.HibernateProxy;

import java.util.Objects;
import java.util.function.Function;

/**
 * Shared Hibernate-proxy-safe identity helpers for JPA entities.
 */
final class JpaEntitySupport {

    private JpaEntitySupport() {
    }

    static <T> boolean equalsById(T self, Object other, Class<T> entityClass, Function<T, Long> idExtractor) {
        if (self == other) {
            return true;
        }
        if (other == null || effectiveClass(self) != effectiveClass(other)) {
            return false;
        }
        Long selfId = extractId(self, entityClass, idExtractor);
        Long otherId = extractId(other, entityClass, idExtractor);
        return selfId != null && Objects.equals(selfId, otherId);
    }

    static int hashCodeByClass(Object entity) {
        return effectiveClass(entity).hashCode();
    }

    private static Class<?> effectiveClass(Object entity) {
        return entity instanceof HibernateProxy proxy
                ? proxy.getHibernateLazyInitializer().getPersistentClass()
                : entity.getClass();
    }

    private static <T> Long extractId(Object entity, Class<T> entityClass, Function<T, Long> idExtractor) {
        if (entity instanceof HibernateProxy proxy) {
            Object identifier = proxy.getHibernateLazyInitializer().getIdentifier();
            return identifier instanceof Long id ? id : null;
        }
        return idExtractor.apply(entityClass.cast(entity));
    }
}
