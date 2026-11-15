package com.pickip.webhook.discord;

import com.pickip.platform.config.DiscordGatewayRetryProperties;
import com.pickip.webhook.retry.ReactionIngressRetryQueue;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

@Component
public class DiscordGatewayRetryQueue {
    private final ReactionIngressRetryQueue<DiscordGatewayReaction> queue;

    public DiscordGatewayRetryQueue(DiscordReactionGatewayHandler handler,
                                    DiscordGatewayRetryProperties properties) {
        this.queue = new ReactionIngressRetryQueue<>("Discord Gateway", "discord-gateway-retry",
                DiscordGatewayReaction::eventId, handler::accept,
                new ReactionIngressRetryQueue.Policy(
                        properties.capacity(), properties.initialDelay(), properties.maxDelay()));
    }

    void submit(DiscordGatewayReaction reaction) { queue.submit(reaction); }
    public int pendingCount() { return queue.pendingCount(); }
    public int capacity() { return queue.capacity(); }
    public long recoveredCount() { return queue.recoveredCount(); }
    public long droppedCount() { return queue.droppedCount(); }

    @PreDestroy
    public void stop() { queue.close(); }
}
