package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.RequestItemUnitEntity;

import java.util.Collection;
import java.util.List;

/**
 * Spring Data repository for {@link RequestItemUnitEntity} with batch loading of units and storage locations.
 */
public interface RequestItemUnitRepository extends JpaRepository<RequestItemUnitEntity, Long> {

    @Query("""
            SELECT riu
            FROM RequestItemUnitEntity riu
            JOIN FETCH riu.unit u
            JOIN FETCH u.storageLocation
            WHERE riu.requestItem.id IN :requestItemIds
            ORDER BY riu.id ASC
            """)
    List<RequestItemUnitEntity> findByRequestItemIdInOrderByIdAsc(
            @Param("requestItemIds") Collection<Long> requestItemIds
    );

    @Query("""
            SELECT riu.unit
            FROM RequestItemUnitEntity riu
            JOIN riu.requestItem ri
            WHERE ri.request.id = :requestId
            ORDER BY riu.id ASC
            """)
    List<EquipmentUnitEntity> findAssignedUnitsByRequestId(@Param("requestId") Long requestId);
}
