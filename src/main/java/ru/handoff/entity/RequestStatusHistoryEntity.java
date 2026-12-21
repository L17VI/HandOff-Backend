package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Audit trail entry for a request status transition mapped to {@code request_status_history}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "request_status_history")
public class RequestStatusHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private RequestEntity request;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 50)
    private RequestStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 50)
    private RequestStatus toStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by_user_id")
    private UserEntity changedByUser;

    @Column(name = "comment", columnDefinition = "text")
    private String comment;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    @PrePersist
    protected void onCreate() {
        if (changedAt == null) {
            changedAt = Instant.now();
        }
    }

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(this, o, RequestStatusHistoryEntity.class, RequestStatusHistoryEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "RequestStatusHistoryEntity(id=" + id
                + ", fromStatus=" + fromStatus
                + ", toStatus=" + toStatus
                + ", changedAt=" + changedAt + ")";
    }
}
