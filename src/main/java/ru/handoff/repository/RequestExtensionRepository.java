package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.RequestExtensionEntity;

import java.util.Collection;
import java.util.List;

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
}
