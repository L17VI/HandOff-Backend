package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Equipment storage address entity mapped to {@code storage_locations}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "storage_locations")
public class StorageLocationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "location_type", nullable = false, length = 50)
    private StorageLocationType locationType;

    @Column(name = "building", length = 150)
    private String building;

    @Column(name = "room", nullable = false, length = 100)
    private String room;

    @Column(name = "sector", length = 100)
    private String sector;

    @Column(name = "box_number", length = 100)
    private String boxNumber;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "is_archived", nullable = false)
    private boolean isArchived = false;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(
                this, o, StorageLocationEntity.class, StorageLocationEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "StorageLocationEntity(id=" + id
                + ", locationType=" + locationType
                + ", building=" + building
                + ", room=" + room
                + ", sector=" + sector
                + ", boxNumber=" + boxNumber
                + ", isArchived=" + isArchived + ")";
    }
}
