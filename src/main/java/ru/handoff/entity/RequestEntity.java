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
 * Equipment booking request entity mapped to {@code requests}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "requests")
public class RequestEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private EventEntity event;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_type_id")
    private TaskTypeEntity taskType;

    @Column(name = "usage_location", nullable = false, length = 500)
    private String usageLocation;

    @Column(name = "usage_building", length = 150)
    private String usageBuilding;

    @Enumerated(EnumType.STRING)
    @Column(name = "usage_location_type", nullable = false, length = 30)
    private UsageLocationType usageLocationType = UsageLocationType.OTHER;

    @Column(name = "start_date", nullable = false)
    private Instant startDate;

    @Column(name = "end_date", nullable = false)
    private Instant endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 50)
    private RequestStatus status = RequestStatus.PENDING;

    @Column(name = "has_pending_extension", nullable = false)
    private boolean hasPendingExtension = false;

    @Column(name = "purpose", nullable = false, columnDefinition = "text")
    private String purpose;

    @Column(name = "reviewed_by_user_id")
    private Long reviewedByUserId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "rejection_reason", columnDefinition = "text")
    private String rejectionReason;

    @Column(name = "actual_issued_at")
    private Instant actualIssuedAt;

    @Column(name = "issued_by_user_id")
    private Long issuedByUserId;

    @Column(name = "actual_returned_at")
    private Instant actualReturnedAt;

    @Column(name = "received_by_user_id")
    private Long receivedByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (usageLocationType == null) {
            usageLocationType = UsageLocationType.OTHER;
        }
        if (status == null) {
            status = RequestStatus.PENDING;
        }
    }

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(this, o, RequestEntity.class, RequestEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "RequestEntity(id=" + id
                + ", status=" + status
                + ", usageLocationType=" + usageLocationType
                + ", startDate=" + startDate
                + ", endDate=" + endDate
                + ", hasPendingExtension=" + hasPendingExtension
                + ", createdAt=" + createdAt + ")";
    }
}
