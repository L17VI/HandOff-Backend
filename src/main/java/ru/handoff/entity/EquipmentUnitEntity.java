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
 * Physical equipment unit entity mapped to {@code equipment_units}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "equipment_units")
public class EquipmentUnitEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "model_id", nullable = false)
    private EquipmentModelEntity model;

    @Column(name = "inventory_number", unique = true, length = 100)
    private String inventoryNumber;

    @Column(name = "serial_number", length = 150)
    private String serialNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "owner_info", nullable = false, length = 50)
    private OwnerInfo ownerInfo;

    @Column(name = "requires_university_pass", nullable = false)
    private boolean requiresUniversityPass = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_status", nullable = false, length = 50)
    private ConditionStatus conditionStatus;

    @Column(name = "condition_notes", columnDefinition = "text")
    private String conditionNotes;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storage_location_id", nullable = false)
    private StorageLocationEntity storageLocation;

    @Column(name = "is_booking_blocked", nullable = false)
    private boolean isBookingBlocked = false;

    @Column(name = "block_reason", columnDefinition = "text")
    private String blockReason;

    @Column(name = "is_archived", nullable = false)
    private boolean isArchived = false;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(
                this, o, EquipmentUnitEntity.class, EquipmentUnitEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "EquipmentUnitEntity(id=" + id
                + ", inventoryNumber=" + inventoryNumber
                + ", ownerInfo=" + ownerInfo
                + ", conditionStatus=" + conditionStatus
                + ", isBookingBlocked=" + isBookingBlocked
                + ", isArchived=" + isArchived + ")";
    }
}
