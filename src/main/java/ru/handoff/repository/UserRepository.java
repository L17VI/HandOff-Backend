package ru.handoff.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.handoff.entity.UserEntity;

import java.util.Optional;

/**
 * Spring Data repository for {@link UserEntity}.
 */
public interface UserRepository extends JpaRepository<UserEntity, Long> {

    Optional<UserEntity> findByEmailIgnoreCase(String email);
}
