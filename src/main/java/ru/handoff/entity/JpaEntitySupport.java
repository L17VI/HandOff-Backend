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

    static <T, ID> boolean equalsById(T self, Object other, Class<T> entityClass, Function<T, ID> idExtractor) {
        if (self == other) {
            return true;
        }
        if (other == null || effectiveClass(self) != effectiveClass(other)) {
            return false;
        }
        Object selfId = extractId(self, entityClass, idExtractor);
        Object otherId = extractId(other, entityClass, idExtractor);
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

    private static <T, ID> Object extractId(Object entity, Class<T> entityClass, Function<T, ID> idExtractor) {
        if (entity instanceof HibernateProxy proxy) {
            return proxy.getHibernateLazyInitializer().getIdentifier();
        }
        return idExtractor.apply(entityClass.cast(entity));
    }
}
