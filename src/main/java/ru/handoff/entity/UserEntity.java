package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * User account entity mapped to {@code users}.
 * Never includes {@code passwordHash} or lazy associations in {@code toString()} or {@code equals()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "users")
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    @Column(name = "phone_or_telegram", length = 150)
    private String phoneOrTelegram;

    @Column(name = "is_trusted", nullable = false)
    private boolean isTrusted = false;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    @PreUpdate
    protected void onUpdate() {
        Instant now = Instant.now();
        // Guard against minor clock skew between application host and PostgreSQL container.
        updatedAt = (createdAt != null && now.isBefore(createdAt)) ? createdAt : now;
    }

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(this, o, UserEntity.class, UserEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "UserEntity(id=" + id
                + ", email=" + email
                + ", isTrusted=" + isTrusted
                + ", isActive=" + isActive + ")";
    }
}
