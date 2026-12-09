package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import ru.handoff.entity.StorageLocationEntity;

/**
 * Spring Data repository for {@link StorageLocationEntity} with dynamic Criteria filtering.
 */
public interface StorageLocationRepository
        extends JpaRepository<StorageLocationEntity, Long>, JpaSpecificationExecutor<StorageLocationEntity> {
}
