package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.RequestItemEntity;
import ru.handoff.entity.RequestStatus;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Spring Data repository for {@link RequestItemEntity} with batch loading and overlap checks.
 */
public interface RequestItemRepository extends JpaRepository<RequestItemEntity, Long> {

    @Query("""
            SELECT ri
            FROM RequestItemEntity ri
            JOIN FETCH ri.model
            WHERE ri.request.id IN :requestIds
            ORDER BY ri.id ASC
            """)
    List<RequestItemEntity> findByRequestIdInOrderByIdAsc(@Param("requestIds") Collection<Long> requestIds);

    @Query("""
            SELECT CASE WHEN COUNT(ri) > 0 THEN true ELSE false END
            FROM RequestItemEntity ri
            JOIN ri.request r
            WHERE ri.model.id IN :modelIds
              AND r.status IN :statuses
              AND r.startDate < :rangeEnd
              AND r.endDate > :rangeStart
            """)
    boolean existsOverlappingRequestForModels(
            @Param("modelIds") Collection<Long> modelIds,
            @Param("statuses") Collection<RequestStatus> statuses,
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd
    );

    @Query("""
            SELECT CASE WHEN COUNT(ri) > 0 THEN true ELSE false END
            FROM RequestItemEntity ri
            JOIN ri.request r
            WHERE ri.model.id IN :modelIds
              AND r.status IN :statuses
              AND r.startDate < :rangeEnd
              AND r.endDate > :rangeStart
              AND r.id <> :excludeRequestId
            """)
    boolean existsOverlappingRequestForModelsExcluding(
            @Param("modelIds") Collection<Long> modelIds,
            @Param("statuses") Collection<RequestStatus> statuses,
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd,
            @Param("excludeRequestId") Long excludeRequestId
    );

    @Query("""
            SELECT CASE WHEN COUNT(ri) > 0 THEN true ELSE false END
            FROM RequestItemEntity ri
            JOIN ri.request r
            WHERE ri.model.id = :modelId
              AND r.status IN :statuses
            """)
    boolean existsByModelIdAndRequestStatusIn(
            @Param("modelId") Long modelId,
            @Param("statuses") Collection<RequestStatus> statuses
    );
}
