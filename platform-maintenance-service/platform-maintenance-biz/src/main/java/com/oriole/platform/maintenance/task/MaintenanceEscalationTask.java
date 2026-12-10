package com.oriole.platform.maintenance.task;

import com.oriole.platform.maintenance.service.MaintenanceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class MaintenanceEscalationTask {

    private final MaintenanceService maintenanceService;

    public MaintenanceEscalationTask(MaintenanceService maintenanceService) {
        this.maintenanceService = maintenanceService;
    }

    @Scheduled(cron = "${maintenance.escalation.scan-cron:0 */5 * * * *}")
    public void escalateExpiredTickets() {
        log.info("maintenance escalation scan started. task=maintenanceEscalation");
        try {
            maintenanceService.escalateExpired();
        } catch (RuntimeException exception) {
            log.error("maintenance escalation scan failed. task=maintenanceEscalation", exception);
            throw exception;
        }
    }

    @Scheduled(fixedDelayString = "${maintenance.room-sync.scan-delay-ms:30000}")
    public void deliverRoomAvailabilityUpdates() {
        try {
            maintenanceService.dispatchRoomAvailabilityUpdates();
        } catch (RuntimeException exception) {
            log.error("maintenance room availability delivery scan failed. task=maintenanceRoomAvailability", exception);
            throw exception;
        }
    }
}
