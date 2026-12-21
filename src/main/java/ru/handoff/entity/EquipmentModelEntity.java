package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Equipment model catalog entity mapped to {@code equipment_models}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "equipment_models")
public class EquipmentModelEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "brand", length = 100)
    private String brand;

    @Column(name = "model", length = 150)
    private String model;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private EquipmentCategoryEntity category;

    @Column(name = "photo_url", length = 500)
    private String photoUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "specs", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> specs = new LinkedHashMap<>();

    @Column(name = "is_booking_blocked", nullable = false)
    private boolean isBookingBlocked = false;

    @Column(name = "block_reason", columnDefinition = "text")
    private String blockReason;

    @Column(name = "max_booking_days_override")
    private Integer maxBookingDaysOverride;

    @Column(name = "min_advance_hours_override")
    private Integer minAdvanceHoursOverride;

    @Column(name = "is_archived", nullable = false)
    private boolean isArchived = false;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "equipment_model_allowed_task_types",
            joinColumns = @JoinColumn(name = "model_id"),
            inverseJoinColumns = @JoinColumn(name = "task_type_id")
    )
    private Set<TaskTypeEntity> allowedTaskTypes = new LinkedHashSet<>();

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (specs == null) {
            specs = new LinkedHashMap<>();
        }
    }

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(
                this, o, EquipmentModelEntity.class, EquipmentModelEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "EquipmentModelEntity(id=" + id
                + ", name=" + name
                + ", brand=" + brand
                + ", model=" + model
                + ", isBookingBlocked=" + isBookingBlocked
                + ", isArchived=" + isArchived + ")";
    }
}
