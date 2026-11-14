package com.pickip.platform.service;

import java.time.Instant;
import java.util.List;

public interface PlatformEventQueue {
    void resume(List<Long> connectionIds, Instant now);
    void discard(Long connectionId);
}
