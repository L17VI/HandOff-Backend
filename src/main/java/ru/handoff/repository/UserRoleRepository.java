package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.List;

/**
 * Spring Data repository for {@link UserRoleEntity} with active-window queries.
 */
public interface UserRoleRepository extends JpaRepository<UserRoleEntity, Long> {

    /**
     * Fetches all active role assignments for an active user at {@code now}.
     *
     * @param userId target user identifier
     * @param now    evaluation timestamp (UTC)
     * @return active {@link UserRoleEntity} records with eagerly loaded {@code role}
     */
    @Query("""
            SELECT ur
            FROM UserRoleEntity ur
            JOIN FETCH ur.role
            WHERE ur.user.id = :userId
              AND ur.user.isActive = true
              AND ur.validFrom <= :now
              AND (ur.validUntil IS NULL OR ur.validUntil >= :now)
            ORDER BY ur.id ASC
            """)
    List<UserRoleEntity> findActiveUserRoles(@Param("userId") Long userId, @Param("now") Instant now);

    default List<UserRoleEntity> findActiveUserRoles(Long userId) {
        return findActiveUserRoles(userId, Instant.now());
    }
}
