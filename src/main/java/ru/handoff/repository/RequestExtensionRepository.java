package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link RequestExtensionEntity}.
 */
public interface RequestExtensionRepository extends JpaRepository<RequestExtensionEntity, Long> {

    @Query("""
            SELECT re
            FROM RequestExtensionEntity re
            JOIN FETCH re.requestedByUser
            WHERE re.request.id IN :requestIds
            ORDER BY re.id ASC
            """)
    List<RequestExtensionEntity> findByRequestIdInOrderByIdAsc(@Param("requestIds") Collection<Long> requestIds);

    Optional<RequestExtensionEntity> findByIdAndRequestId(Long id, Long requestId);

    @Query("SELECT re.status FROM RequestExtensionEntity re WHERE re.id = :id")
    Optional<RequestExtensionStatus> findStatusById(@Param("id") Long id);
}
