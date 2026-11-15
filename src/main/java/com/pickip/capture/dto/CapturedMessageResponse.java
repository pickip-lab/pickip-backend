package com.pickip.capture.dto;

import com.pickip.capture.domain.CapturedMessage;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionCategory;

import java.time.Instant;
import java.util.List;

public record CapturedMessageResponse(Long id, Long connectionId, PlatformProvider provider,
                                      String workspaceId, String workspaceName,
                                      String channelId, String channelName, String messageId, String messageTs,
                                      String messageText, String authorId, String authorName,
                                      String permalink, Instant messageCreatedAt, Instant capturedAt,
                                      boolean categoriesCustomized,
                                      List<CategoryResponse> categories,
                                      List<CategoryResponse> captureTriggers) {
    public static CapturedMessageResponse from(CapturedMessage message) {
        return new CapturedMessageResponse(message.id(), message.connectionId(), message.provider(),
                message.workspaceId(), message.workspaceName(), message.channelId(), message.channelName(),
                message.messageId(), message.messageId(), message.messageText(), message.authorId(), message.authorName(),
                message.permalink(), message.messageCreatedAt(), message.capturedAt(),
                message.categoriesCustomized(),
                message.categories().stream()
                        .map(category -> new CategoryResponse(category.category(), category.triggerEmoji()))
                        .toList(),
                message.captureTriggers().stream()
                        .map(category -> new CategoryResponse(category.category(), category.triggerEmoji()))
                        .toList());
    }

    public record CategoryResponse(ReactionCategory category, String triggerEmoji) {}
}
