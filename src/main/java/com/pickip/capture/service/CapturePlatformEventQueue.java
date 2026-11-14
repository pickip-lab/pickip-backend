package com.pickip.capture.service;

import com.pickip.capture.repository.CaptureInboxRepository;
import com.pickip.platform.service.PlatformEventQueue;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class CapturePlatformEventQueue implements PlatformEventQueue {
    private final CaptureInboxRepository inbox;

    public CapturePlatformEventQueue(CaptureInboxRepository inbox) { this.inbox = inbox; }

    @Override
    public void resume(List<Long> connectionIds, Instant now) { inbox.resume(connectionIds, now); }

    @Override
    public void discard(Long connectionId) { inbox.discard(connectionId); }
}
