package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Equipment recommendation ("also borrowed with this") entity mapped to {@code equipment_recommendations}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "equipment_recommendations")
public class EquipmentRecommendationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_category_id")
    private EquipmentCategoryEntity sourceCategory;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_model_id")
    private EquipmentModelEntity sourceModel;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recommended_model_id", nullable = false)
    private EquipmentModelEntity recommendedModel;

    @Column(name = "recommended_quantity", nullable = false)
    private int recommendedQuantity = 1;

    @Column(name = "is_mandatory_hint", nullable = false)
    private boolean isMandatoryHint = false;

    @Column(name = "note", length = 255)
    private String note;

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
                this, o, EquipmentRecommendationEntity.class, EquipmentRecommendationEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "EquipmentRecommendationEntity(id=" + id
                + ", recommendedQuantity=" + recommendedQuantity
                + ", isMandatoryHint=" + isMandatoryHint + ")";
    }
}
