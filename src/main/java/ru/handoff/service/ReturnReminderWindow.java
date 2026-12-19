package ru.handoff.service;

/**
 * Reminder windows for issued requests approaching their return deadline.
 */
public enum ReturnReminderWindow {
    WITHIN_24_HOURS("24 ч"),
    WITHIN_2_HOURS("2 ч");

    private final String label;

    ReturnReminderWindow(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
