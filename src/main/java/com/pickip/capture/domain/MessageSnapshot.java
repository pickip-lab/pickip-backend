package com.pickip.capture.domain;

import java.time.Instant;

public record MessageSnapshot(String text, String authorId, String authorName,
                              String channelName, String permalink, Instant createdAt) {}
