package ru.handoff.repository;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.RequestStatus;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link EquipmentUnitEntity} with dynamic Criteria filtering,
 * eager association graphs, and parameterized booking occupancy queries.
 */
public interface EquipmentUnitRepository
        extends JpaRepository<EquipmentUnitEntity, Long>, JpaSpecificationExecutor<EquipmentUnitEntity> {

    @Override
    @EntityGraph(attributePaths = {"model", "storageLocation"})
    List<EquipmentUnitEntity> findAll(Specification<EquipmentUnitEntity> spec, Sort sort);

    @EntityGraph(attributePaths = {"model", "storageLocation"})
    Optional<EquipmentUnitEntity> findWithDetailsById(Long id);

    /**
     * Batch-loads physical units with their models and storage locations by identifiers.
     */
    @Query("""
            SELECT u
            FROM EquipmentUnitEntity u
            JOIN FETCH u.model
            JOIN FETCH u.storageLocation
            WHERE u.id IN :ids
            ORDER BY u.id ASC
            """)
    List<EquipmentUnitEntity> findWithDetailsByIdIn(@Param("ids") Collection<Long> ids);

    /**
     * Batch-loads all working, unblocked physical units with their storage locations for the given model IDs.
     */
    @Query("""
            SELECT u
            FROM EquipmentUnitEntity u
            JOIN FETCH u.storageLocation
            WHERE u.model.id IN :modelIds
              AND u.conditionStatus = ru.handoff.entity.ConditionStatus.WORKING
              AND u.isBookingBlocked = false
              AND u.isArchived = false
            ORDER BY u.id ASC
            """)
    List<EquipmentUnitEntity> findWorkingUnblockedWithLocationByModelIds(
            @Param("modelIds") Collection<Long> modelIds
    );

    boolean existsByStorageLocationIdAndIsArchivedFalse(Long storageLocationId);

    boolean existsByInventoryNumberIgnoreCase(String inventoryNumber);

    boolean existsByInventoryNumberIgnoreCaseAndIdNot(String inventoryNumber, Long id);

    /**
     * Finds identifiers of physical units reserved by active requests overlapping {@code [rangeStart, rangeEnd)}.
     */
    @Query(
            value = """
                    SELECT DISTINCT riu.unit_id
                    FROM request_item_units riu
                    JOIN request_items ri ON ri.id = riu.request_item_id
                    JOIN requests r ON r.id = ri.request_id
                    WHERE r.status IN ('APPROVED', 'ISSUED', 'OVERDUE')
                      AND r.start_date < :rangeEnd
                      AND r.end_date > :rangeStart
                    """,
            nativeQuery = true
    )
    List<Long> findOccupiedUnitIds(
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd
    );

    /**
     * Finds identifiers of physical units reserved by active requests overlapping {@code [rangeStart, rangeEnd)}
     * excluding a specific request (used for extension interval checks).
     */
    @Query(
            value = """
                    SELECT DISTINCT riu.unit_id
                    FROM request_item_units riu
                    JOIN request_items ri ON ri.id = riu.request_item_id
                    JOIN requests r ON r.id = ri.request_id
                    WHERE r.status IN ('APPROVED', 'ISSUED', 'OVERDUE')
                      AND r.start_date < :rangeEnd
                      AND r.end_date > :rangeStart
                      AND r.id <> :excludeRequestId
                    """,
            nativeQuery = true
    )
    List<Long> findOccupiedUnitIdsExcludingRequest(
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd,
            @Param("excludeRequestId") Long excludeRequestId
    );

    /**
     * Loads occupied {@code (unitId, startDate, endDate)} intervals for the given units
     * intersecting {@code [windowStart, windowEnd)}.
     */
    @Query("""
            SELECT new ru.handoff.repository.UnitOccupancyInterval(u.id, r.startDate, r.endDate)
            FROM RequestItemUnitEntity riu
            JOIN riu.unit u
            JOIN riu.requestItem ri
            JOIN ri.request r
            WHERE u.id IN :unitIds
              AND r.status IN :occupiedStatuses
              AND r.startDate < :windowEnd
              AND r.endDate > :windowStart
            """)
    List<UnitOccupancyInterval> findOccupiedUnitIntervals(
            @Param("unitIds") Collection<Long> unitIds,
            @Param("occupiedStatuses") Collection<RequestStatus> occupiedStatuses,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd
    );
}
