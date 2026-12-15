package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Line item inside a booking request mapped to {@code request_items}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "request_items")
public class RequestItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private RequestEntity request;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "model_id", nullable = false)
    private EquipmentModelEntity model;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(this, o, RequestItemEntity.class, RequestItemEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "RequestItemEntity(id=" + id
                + ", quantity=" + quantity + ")";
    }
}
