package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link UserRoleEntity} with active-window and management queries.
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

    /**
     * Batch-fetches all role assignments for a non-empty collection of users to avoid N+1 queries.
     */
    @Query("""
            SELECT ur
            FROM UserRoleEntity ur
            JOIN FETCH ur.role
            WHERE ur.user.id IN :userIds
            ORDER BY ur.id ASC
            """)
    List<UserRoleEntity> findAllByUserIdInOrderByIdAsc(@Param("userIds") Collection<Long> userIds);

    /**
     * Fetches all role assignments for a single user ordered by assignment id.
     */
    @Query("""
            SELECT ur
            FROM UserRoleEntity ur
            JOIN FETCH ur.role
            WHERE ur.user.id = :userId
            ORDER BY ur.id ASC
            """)
    List<UserRoleEntity> findAllByUserIdOrderByIdAsc(@Param("userId") Long userId);

    /**
     * Fetches a role assignment with its user and role eagerly loaded for ownership and self-lockout checks.
     */
    @Query("""
            SELECT ur
            FROM UserRoleEntity ur
            JOIN FETCH ur.user
            JOIN FETCH ur.role
            WHERE ur.id = :id
            """)
    Optional<UserRoleEntity> findByIdWithUserAndRole(@Param("id") Long id);

    /**
     * Checks whether the user already has a time-overlapping grant for the same {@code (roleCode, eventId)}.
     */
    @Query("""
            SELECT CASE WHEN COUNT(ur) > 0 THEN true ELSE false END
            FROM UserRoleEntity ur
            WHERE ur.user.id = :userId
              AND ur.role.code = :roleCode
              AND ((CAST(:eventId AS long) IS NULL AND ur.eventId IS NULL) OR ur.eventId = :eventId)
              AND (ur.validUntil IS NULL OR ur.validUntil > :validFrom)
              AND (CAST(:validUntil AS instant) IS NULL OR ur.validFrom < :validUntil)
            """)
    boolean existsOverlappingRoleAssignment(
            @Param("userId") Long userId,
            @Param("roleCode") RoleCode roleCode,
            @Param("eventId") Long eventId,
            @Param("validFrom") Instant validFrom,
            @Param("validUntil") Instant validUntil
    );
}
