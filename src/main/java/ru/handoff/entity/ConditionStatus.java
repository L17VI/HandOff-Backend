package ru.handoff.entity;

/**
 * Physical condition status matching {@code equipment_units.condition_status} check constraint.
 */
public enum ConditionStatus {
    WORKING,
    DEFECTIVE,
    IN_REPAIR,
    LOST,
    WRITTEN_OFF
}
