package ru.handoff.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.handoff.entity.PasswordResetTokenEntity;

import java.time.Instant;
import java.util.Optional;

/**
 * Spring Data repository for {@link PasswordResetTokenEntity}.
 */
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT prt FROM PasswordResetTokenEntity prt WHERE prt.tokenHash = :tokenHash")
    Optional<PasswordResetTokenEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PasswordResetTokenEntity prt
            SET prt.usedAt = :usedAt
            WHERE prt.user.id = :userId AND prt.usedAt IS NULL
            """)
    int markAllUnusedAsUsedByUserId(@Param("userId") Long userId, @Param("usedAt") Instant usedAt);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PasswordResetTokenEntity prt WHERE prt.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
