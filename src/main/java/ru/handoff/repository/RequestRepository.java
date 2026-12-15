package ru.handoff.repository;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import ru.handoff.entity.RequestEntity;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link RequestEntity} with dynamic Criteria filtering support.
 */
public interface RequestRepository
        extends JpaRepository<RequestEntity, Long>, JpaSpecificationExecutor<RequestEntity> {

    @Override
    @EntityGraph(attributePaths = {"user", "event", "taskType"})
    List<RequestEntity> findAll(Specification<RequestEntity> spec, Sort sort);

    @EntityGraph(attributePaths = {"user", "event", "taskType"})
    Optional<RequestEntity> findWithDetailsById(Long id);
}
