package ru.handoff.entity;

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
 * Physical equipment unit assignment for a request line item mapped to {@code request_item_units}.
 * Never touches lazy associations in {@code toString()}, {@code equals()}, or {@code hashCode()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "request_item_units")
public class RequestItemUnitEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_item_id", nullable = false)
    private RequestItemEntity requestItem;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "unit_id", nullable = false)
    private EquipmentUnitEntity unit;

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(this, o, RequestItemUnitEntity.class, RequestItemUnitEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "RequestItemUnitEntity(id=" + id + ")";
    }
}
