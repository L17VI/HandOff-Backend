package ru.handoff.repository;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;
import ru.handoff.entity.TaskTypeEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Parameterized JPA Criteria specifications for filtering catalog {@link EquipmentModelEntity} records.
 */
public final class EquipmentModelSpecifications {

    private EquipmentModelSpecifications() {
    }

    public static Specification<EquipmentModelEntity> withFilters(
            Long categoryId,
            Long taskTypeId,
            String search,
            boolean includeBlocked
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }

            if (taskTypeId != null) {
                Subquery<Long> taskTypeSubquery = query.subquery(Long.class);
                Root<EquipmentModelEntity> subModel = taskTypeSubquery.from(EquipmentModelEntity.class);
                Join<EquipmentModelEntity, TaskTypeEntity> allowedTaskType = subModel.join("allowedTaskTypes");
                taskTypeSubquery.select(cb.literal(1L));
                taskTypeSubquery.where(
                        cb.equal(subModel.get("id"), root.get("id")),
                        cb.equal(allowedTaskType.get("id"), taskTypeId)
                );
                predicates.add(cb.or(
                        cb.isEmpty(root.get("allowedTaskTypes")),
                        cb.exists(taskTypeSubquery)
                ));
            }

            if (search != null && !search.isBlank()) {
                predicates.add(cb.or(
                        SpecificationSupport.containsIgnoreCase(cb, root.get("name"), search),
                        SpecificationSupport.containsIgnoreCase(cb, root.get("brand"), search),
                        SpecificationSupport.containsIgnoreCase(cb, root.get("model"), search)
                ));
            }

            if (!includeBlocked) {
                predicates.add(cb.isFalse(root.get("isBookingBlocked")));

                Subquery<Long> workingUnitSubquery = query.subquery(Long.class);
                Root<EquipmentUnitEntity> unit = workingUnitSubquery.from(EquipmentUnitEntity.class);
                workingUnitSubquery.select(cb.literal(1L));
                workingUnitSubquery.where(
                        cb.equal(unit.get("model"), root),
                        cb.equal(unit.get("conditionStatus"), ConditionStatus.WORKING),
                        cb.isFalse(unit.get("isBookingBlocked"))
                );
                predicates.add(cb.exists(workingUnitSubquery));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
