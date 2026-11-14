package com.pickip.capture.domain;

import com.pickip.platform.domain.PlatformProvider;

import java.time.Instant;
import java.util.List;

public record CapturedMessage(Long id, Long connectionId, PlatformProvider provider,
                              String workspaceId, String workspaceName,
                              String channelId, String channelName, String messageTs,
                              String messageText, String authorId, String authorName,
                              String permalink, Instant messageCreatedAt, Instant capturedAt,
                              boolean categoriesCustomized,
                              List<CapturedMessageCategory> categories,
                              List<CapturedMessageCategory> captureTriggers) {
    public CapturedMessage withCategories(List<CapturedMessageCategory> effective,
                                          List<CapturedMessageCategory> original) {
        return new CapturedMessage(id, connectionId, provider, workspaceId, workspaceName,
                channelId, channelName, messageTs, messageText, authorId, authorName,
                permalink, messageCreatedAt, capturedAt, categoriesCustomized,
                List.copyOf(effective), List.copyOf(original));
    }
}
