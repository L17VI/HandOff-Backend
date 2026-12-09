package ru.handoff.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Task type dictionary entity mapped to {@code task_types}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "task_types")
public class TaskTypeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 50)
    private String code;

    @Column(name = "name", nullable = false, unique = true, length = 100)
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Override
    public final boolean equals(Object o) {
        return JpaEntitySupport.equalsById(this, o, TaskTypeEntity.class, TaskTypeEntity::getId);
    }

    @Override
    public final int hashCode() {
        return JpaEntitySupport.hashCodeByClass(this);
    }

    @Override
    public String toString() {
        return "TaskTypeEntity(id=" + id + ", code=" + code + ", name=" + name + ")";
    }
}
