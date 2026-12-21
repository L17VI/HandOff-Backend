package ru.handoff.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Triggers periodic execution of request lifecycle maintenance jobs.
 */
@Component
public class RequestLifecycleScheduler {

    private final RequestLifecycleMaintenanceService maintenanceService;

    public RequestLifecycleScheduler(RequestLifecycleMaintenanceService maintenanceService) {
        this.maintenanceService = Objects.requireNonNull(maintenanceService, "maintenanceService must not be null");
    }

    @Scheduled(fixedDelayString = "${app.scheduling.return-reminders-fixed-delay-ms:300000}")
    public void runReturnReminders() {
        maintenanceService.processReturnReminders();
    }

    @Scheduled(fixedDelayString = "${app.scheduling.overdue-fixed-delay-ms:60000}")
    public void runOverdueChecks() {
        maintenanceService.processOverdueRequests();
    }

    @Scheduled(fixedDelayString = "${app.scheduling.expiration-fixed-delay-ms:60000}")
    public void runExpirationChecks() {
        maintenanceService.processExpiredRequests();
    }

    @Scheduled(fixedDelayString = "${app.scheduling.token-cleanup-fixed-delay-ms:3600000}")
    public void runAuthTokenCleanup() {
        maintenanceService.purgeExpiredAuthTokens();
    }
}
