package ru.handoff.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.RequestEntity;
import ru.handoff.entity.RequestStatus;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link RequestEntity} with dynamic Criteria filtering support.
 */
public interface RequestRepository
        extends JpaRepository<RequestEntity, Long>, JpaSpecificationExecutor<RequestEntity> {

    @Override
    @EntityGraph(attributePaths = {"user", "event", "taskType"})
    List<RequestEntity> findAll(Specification<RequestEntity> spec, Sort sort);

    @EntityGraph(attributePaths = {"user", "event", "taskType"})
    Optional<RequestEntity> findWithDetailsById(Long id);

    boolean existsByTaskTypeId(Long taskTypeId);

    boolean existsByEventId(Long eventId);

    /**
     * Reads current persisted {@link RequestStatus} directly from DB (bypassing entity L1 state)
     * after acquiring pessimistic locks.
     */
    @Query("SELECT r.status FROM RequestEntity r WHERE r.id = :id")
    Optional<RequestStatus> findStatusById(@Param("id") Long id);

    /**
     * Reads current {@code hasPendingExtension} flag directly from DB (bypassing entity L1 state)
     * after acquiring pessimistic locks.
     */
    @Query("SELECT r.hasPendingExtension FROM RequestEntity r WHERE r.id = :id")
    Optional<Boolean> findHasPendingExtensionById(@Param("id") Long id);

    /**
     * Reads whether {@code receivedByUserId} is already set directly from DB (bypassing entity L1 state)
     * after acquiring pessimistic locks.
     */
    @Query("SELECT (r.receivedByUserId IS NOT NULL) FROM RequestEntity r WHERE r.id = :id")
    Optional<Boolean> isReturnReceivedById(@Param("id") Long id);

    /**
     * Acquires a row-level {@code FOR UPDATE} lock on a single request.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RequestEntity r WHERE r.id = :id")
    Optional<RequestEntity> lockById(@Param("id") Long id);

    /**
     * Finds competing {@code PENDING} requests overlapping {@code [approvedStart, approvedEnd)}
     * for any model in {@code approvedModelIds}, eagerly loading {@code user} for notifications.
     */
    @Query("""
            SELECT r
            FROM RequestEntity r
            JOIN FETCH r.user
            WHERE r.status = ru.handoff.entity.RequestStatus.PENDING
              AND r.id <> :approvedRequestId
              AND r.startDate < :approvedEnd
              AND r.endDate > :approvedStart
              AND EXISTS (
                    SELECT 1
                    FROM RequestItemEntity ri
                    WHERE ri.request = r
                      AND ri.model.id IN :approvedModelIds
              )
            ORDER BY r.id ASC
            """)
    List<RequestEntity> findOverlappingPendingRequestsForModels(
            @Param("approvedRequestId") Long approvedRequestId,
            @Param("approvedStart") Instant approvedStart,
            @Param("approvedEnd") Instant approvedEnd,
            @Param("approvedModelIds") Collection<Long> approvedModelIds
    );

    /**
     * Finds bounded candidate ids of {@code ISSUED} requests whose return deadline falls in {@code (now, horizon]}.
     */
    @Query("""
            SELECT r.id
            FROM RequestEntity r
            WHERE r.status = ru.handoff.entity.RequestStatus.ISSUED
              AND r.endDate > :now
              AND r.endDate <= :horizon
            ORDER BY r.id ASC
            """)
    List<Long> findReturnReminderCandidateIds(
            @Param("now") Instant now,
            @Param("horizon") Instant horizon,
            Pageable pageable
    );

    /**
     * Finds bounded candidate ids of {@code ISSUED} requests whose return deadline is already before {@code now}.
     */
    @Query("""
            SELECT r.id
            FROM RequestEntity r
            WHERE r.status = ru.handoff.entity.RequestStatus.ISSUED
              AND r.endDate < :now
            ORDER BY r.id ASC
            """)
    List<Long> findOverdueCandidateIds(
            @Param("now") Instant now,
            Pageable pageable
    );

    /**
     * Finds bounded candidate ids of {@code PENDING} requests whose start date is at or before {@code now}.
     */
    @Query("""
            SELECT r.id
            FROM RequestEntity r
            WHERE r.status = ru.handoff.entity.RequestStatus.PENDING
              AND r.startDate <= :now
            ORDER BY r.id ASC
            """)
    List<Long> findExpiredPendingCandidateIds(
            @Param("now") Instant now,
            Pageable pageable
    );

    /**
     * Finds bounded candidate ids of {@code APPROVED} requests whose end date is at or before {@code now}.
     */
    @Query("""
            SELECT r.id
            FROM RequestEntity r
            WHERE r.status = ru.handoff.entity.RequestStatus.APPROVED
              AND r.endDate <= :now
            ORDER BY r.id ASC
            """)
    List<Long> findExpiredApprovedCandidateIds(
            @Param("now") Instant now,
            Pageable pageable
    );
}
