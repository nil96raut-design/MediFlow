package com.mediflow.alert.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "mediflow.alerts.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class AlertScheduler {

    private static final Logger log = LoggerFactory.getLogger(AlertScheduler.class);

    private final AlertEngineService alertEngineService;

    public AlertScheduler(AlertEngineService alertEngineService) {
        this.alertEngineService = alertEngineService;
    }

    @Scheduled(cron = "${mediflow.alerts.schedule-cron:0 */5 * * * *}")
    public void runScheduledAlertEvaluation() {
        var summary = alertEngineService.evaluateAllAlerts();
        log.info("Scheduled alert evaluation completed: created={}, updated={}, resolved={}, open={}",
                summary.createdCount(), summary.updatedCount(), summary.resolvedCount(), summary.activeOpenCount());
    }
}
