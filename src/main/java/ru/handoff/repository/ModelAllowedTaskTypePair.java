package ru.handoff.repository;

/**
 * Projection pair linking an equipment model id to an allowed task type id.
 */
public record ModelAllowedTaskTypePair(Long modelId, Long taskTypeId) {
}
