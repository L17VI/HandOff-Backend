package ru.handoff.entity;

/**
 * Return incident categories matching {@code return_issues.issue_type} check constraint.
 */
public enum ReturnIssueType {
    DAMAGE,
    MALFUNCTION,
    MISSING_PART,
    LATE_RETURN,
    OTHER
}
