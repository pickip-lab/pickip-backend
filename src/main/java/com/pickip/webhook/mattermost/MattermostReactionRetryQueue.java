package com.pickip.webhook.mattermost;

import com.pickip.platform.config.MattermostCaptureProperties;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.service.ReactionEventService;
import com.pickip.webhook.retry.ReactionIngressRetryQueue;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
public class MattermostReactionRetryQueue {
    private final ReactionIngressRetryQueue<ReactionEvent> queue;

    public MattermostReactionRetryQueue(ReactionEventService service, MattermostCaptureProperties properties) {
        this.queue = new ReactionIngressRetryQueue<>("Mattermost", "mattermost-reaction-retry",
                ReactionEvent::externalEventId, service::accept,
                new ReactionIngressRetryQueue.Policy(properties.retryCapacity(),
                        properties.retryInitialDelay(), properties.retryMaxDelay()));
    }

    public void submit(ReactionEvent reaction) { queue.submit(reaction); }
    public int pendingCount() { return queue.pendingCount(); }
    public int capacity() { return queue.capacity(); }
    public long recoveredCount() { return queue.recoveredCount(); }
    public long droppedCount() { return queue.droppedCount(); }

    @PreDestroy
    public void stop() { queue.close(); }
}
