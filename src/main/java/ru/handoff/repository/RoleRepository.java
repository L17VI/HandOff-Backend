package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;

import java.util.Optional;

/**
 * Spring Data repository for {@link RoleEntity}.
 */
public interface RoleRepository extends JpaRepository<RoleEntity, Long> {

    Optional<RoleEntity> findByCode(RoleCode code);
}
