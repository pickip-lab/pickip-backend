package com.pickip.capture.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "pickip.capture", name = "enabled", havingValue = "true")
public class CaptureScheduler {
    private final CaptureCoordinator coordinator;

    public CaptureScheduler(CaptureCoordinator coordinator) { this.coordinator = coordinator; }

    @Scheduled(fixedDelayString = "${pickip.capture.poll-interval:5s}")
    public void poll() {
        for (int processed = 0; processed < 100 && coordinator.processNext(); processed++) {
            // Bound each poll; another pass will pick up remaining events.
        }
    }
}
