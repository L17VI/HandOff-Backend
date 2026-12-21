package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.RequestStatusHistoryEntity;

import java.util.Collection;
import java.util.List;

/**
 * Spring Data repository for {@link RequestStatusHistoryEntity}.
 */
public interface RequestStatusHistoryRepository extends JpaRepository<RequestStatusHistoryEntity, Long> {

    @Query("""
            SELECT h
            FROM RequestStatusHistoryEntity h
            LEFT JOIN FETCH h.changedByUser
            WHERE h.request.id IN :requestIds
            ORDER BY h.changedAt ASC, h.id ASC
            """)
    List<RequestStatusHistoryEntity> findByRequestIdInOrderByChangedAtAscIdAsc(
            @Param("requestIds") Collection<Long> requestIds
    );
}
