package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.RequestItemUnitEntity;
import ru.handoff.entity.RequestStatus;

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

    @Modifying(flushAutomatically = true)
    @Query("""
            DELETE FROM RequestItemUnitEntity riu
            WHERE riu.requestItem.id IN (
                SELECT ri.id FROM RequestItemEntity ri WHERE ri.request.id = :requestId
            )
            """)
    int deleteByRequestId(@Param("requestId") Long requestId);

    @Query("""
            SELECT CASE WHEN COUNT(riu) > 0 THEN true ELSE false END
            FROM RequestItemUnitEntity riu
            JOIN riu.requestItem ri
            JOIN ri.request r
            WHERE riu.unit.id = :unitId
              AND r.status IN :statuses
            """)
    boolean existsByUnitIdAndRequestStatusIn(
            @Param("unitId") Long unitId,
            @Param("statuses") Collection<RequestStatus> statuses
    );
}
