package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.ReturnIssueEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link ReturnIssueEntity}.
 */
public interface ReturnIssueRepository extends JpaRepository<ReturnIssueEntity, Long> {

    @Query("""
            SELECT ri
            FROM ReturnIssueEntity ri
            JOIN FETCH ri.unit
            JOIN FETCH ri.reportedByUser
            WHERE ri.request.id IN :requestIds
            ORDER BY ri.id ASC
            """)
    List<ReturnIssueEntity> findByRequestIdInOrderByIdAsc(@Param("requestIds") Collection<Long> requestIds);

    @Query("""
            SELECT ri
            FROM ReturnIssueEntity ri
            JOIN FETCH ri.unit
            JOIN FETCH ri.reportedByUser
            WHERE ri.id = :id
              AND ri.request.id = :requestId
            """)
    Optional<ReturnIssueEntity> findByIdAndRequestId(
            @Param("id") Long id,
            @Param("requestId") Long requestId
    );

    boolean existsByRequestIdAndIsResolvedFalse(Long requestId);
}
