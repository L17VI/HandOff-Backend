package ru.handoff.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import ru.handoff.entity.ConditionStatus;
import ru.handoff.entity.EquipmentModelEntity;
import ru.handoff.entity.EquipmentUnitEntity;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EquipmentModelSpecificationsTest {

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void defaultFiltersShouldExcludeBlockedModelsAndRequireWorkingUnblockedUnit() {
        Root<EquipmentModelEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Subquery<Long> unitSubquery = mock(Subquery.class);
        Root<EquipmentUnitEntity> unitRoot = mock(Root.class);

        Path isBookingBlockedPath = mock(Path.class);
        Path isArchivedPath = mock(Path.class);
        Path unitModelPath = mock(Path.class);
        Path unitStatusPath = mock(Path.class);
        Path unitBlockedPath = mock(Path.class);
        Path unitArchivedPath = mock(Path.class);

        when(root.get("isBookingBlocked")).thenReturn(isBookingBlockedPath);
        when(root.get("isArchived")).thenReturn(isArchivedPath);
        when(query.subquery(Long.class)).thenReturn(unitSubquery);
        when(unitSubquery.from(EquipmentUnitEntity.class)).thenReturn(unitRoot);
        when(unitRoot.get("model")).thenReturn(unitModelPath);
        when(unitRoot.get("conditionStatus")).thenReturn(unitStatusPath);
        when(unitRoot.get("isBookingBlocked")).thenReturn(unitBlockedPath);
        when(unitRoot.get("isArchived")).thenReturn(unitArchivedPath);

        Predicate notBlockedModel = mock(Predicate.class);
        Predicate notArchivedModel = mock(Predicate.class);
        Predicate modelEq = mock(Predicate.class);
        Predicate statusEq = mock(Predicate.class);
        Predicate unitNotBlocked = mock(Predicate.class);
        Predicate unitNotArchived = mock(Predicate.class);
        Predicate unitExists = mock(Predicate.class);
        Predicate combined = mock(Predicate.class);

        when(cb.isFalse(isBookingBlockedPath)).thenReturn(notBlockedModel);
        when(cb.isFalse(isArchivedPath)).thenReturn(notArchivedModel);
        when(cb.literal(1L)).thenReturn(mock(Expression.class));
        when(cb.equal(unitModelPath, root)).thenReturn(modelEq);
        when(cb.equal(unitStatusPath, ConditionStatus.WORKING)).thenReturn(statusEq);
        when(cb.isFalse(unitBlockedPath)).thenReturn(unitNotBlocked);
        when(cb.isFalse(unitArchivedPath)).thenReturn(unitNotArchived);
        when(cb.exists(unitSubquery)).thenReturn(unitExists);
        when(cb.and(any(Predicate.class), any(Predicate.class))).thenReturn(combined);
        when(cb.and(any(Predicate[].class))).thenReturn(combined);

        Specification<EquipmentModelEntity> spec =
                EquipmentModelSpecifications.withFilters(null, null, null, false, false);
        Predicate result = spec.toPredicate(root, query, cb);

        assertThat(result).isSameAs(combined);
        verify(cb).isFalse(isArchivedPath);
        verify(cb).isFalse(isBookingBlockedPath);
        verify(cb).equal(unitStatusPath, ConditionStatus.WORKING);
        verify(cb).isFalse(unitBlockedPath);
        verify(cb).isFalse(unitArchivedPath);
        verify(cb).exists(unitSubquery);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void includeBlockedWithAllFiltersShouldBuildTaskTypeEmptyOrExistsAndEscapedSearch() {
        Root<EquipmentModelEntity> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Subquery<Long> taskTypeSubquery = mock(Subquery.class);
        Root<EquipmentModelEntity> subModel = mock(Root.class);
        Join<Object, Object> allowedTaskJoin = mock(Join.class);

        Path categoryPath = mock(Path.class);
        Path categoryIdPath = mock(Path.class);
        Path<Set<Object>> allowedTaskTypesPath = mock(Path.class);
        Path rootIdPath = mock(Path.class);
        Path subModelIdPath = mock(Path.class);
        Path joinTaskTypeIdPath = mock(Path.class);
        Path namePath = mock(Path.class);
        Path brandPath = mock(Path.class);
        Path modelPath = mock(Path.class);

        when(root.get("category")).thenReturn(categoryPath);
        when(categoryPath.get("id")).thenReturn(categoryIdPath);
        when(root.<Set<Object>>get("allowedTaskTypes")).thenReturn(allowedTaskTypesPath);
        when(root.get("id")).thenReturn(rootIdPath);
        when(root.get("name")).thenReturn(namePath);
        when(root.get("brand")).thenReturn(brandPath);
        when(root.get("model")).thenReturn(modelPath);

        when(query.subquery(Long.class)).thenReturn(taskTypeSubquery);
        when(taskTypeSubquery.from(EquipmentModelEntity.class)).thenReturn(subModel);
        when(subModel.join("allowedTaskTypes")).thenReturn(allowedTaskJoin);
        when(subModel.get("id")).thenReturn(subModelIdPath);
        when(allowedTaskJoin.get("id")).thenReturn(joinTaskTypeIdPath);

        Expression<String> lowerExpr = mock(Expression.class);
        when(cb.lower(any())).thenReturn(lowerExpr);
        when(cb.literal(1L)).thenReturn(mock(Expression.class));
        when(cb.equal(any(), any())).thenReturn(mock(Predicate.class));
        when(cb.isEmpty(allowedTaskTypesPath)).thenReturn(mock(Predicate.class));
        when(cb.exists(any())).thenReturn(mock(Predicate.class));
        when(cb.like(any(), any(String.class), eq(SpecificationSupport.LIKE_ESCAPE_CHAR)))
                .thenReturn(mock(Predicate.class));
        when(cb.or(any(Predicate.class), any(Predicate.class))).thenReturn(mock(Predicate.class));
        when(cb.or(any(Predicate.class), any(Predicate.class), any(Predicate.class)))
                .thenReturn(mock(Predicate.class));
        Predicate combined = mock(Predicate.class);
        when(cb.and(any(Predicate[].class))).thenReturn(combined);

        Specification<EquipmentModelEntity> spec =
                EquipmentModelSpecifications.withFilters(5L, 2L, " 100%_Epson\\X ", true, true);
        Predicate result = spec.toPredicate(root, query, cb);

        assertThat(result).isSameAs(combined);
        verify(cb).equal(categoryIdPath, 5L);
        verify(cb).isEmpty(allowedTaskTypesPath);
        verify(cb).equal(joinTaskTypeIdPath, 2L);
        verify(cb).exists(taskTypeSubquery);
        verify(cb, times(3)).like(
                lowerExpr,
                "%100\\%\\_epson\\\\x%",
                SpecificationSupport.LIKE_ESCAPE_CHAR
        );
        verify(query, never()).subquery(EquipmentUnitEntity.class);
        verify(root, never()).get("isBookingBlocked");
    }
}
