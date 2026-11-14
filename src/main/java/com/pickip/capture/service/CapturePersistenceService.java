package com.pickip.capture.service;

import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.domain.PendingCapture;
import com.pickip.capture.repository.CaptureInboxRepository;
import com.pickip.capture.repository.CapturedMessageMutationRepository;
import com.pickip.capture.repository.CapturedMessageRepository;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class CapturePersistenceService {
    private final CaptureInboxRepository inbox;
    private final CapturedMessageRepository messages;
    private final CapturedMessageMutationRepository mutations;

    public CapturePersistenceService(CaptureInboxRepository inbox, CapturedMessageRepository messages,
                                     CapturedMessageMutationRepository mutations) {
        this.inbox = inbox;
        this.messages = messages;
        this.mutations = mutations;
    }

    @Transactional
    public void capture(PendingCapture event, Long userId, PlatformProvider provider, String workspaceName,
                        MessageSnapshot snapshot, Instant now) {
        if (!mutations.lockActiveUser(userId)) {
            inbox.ignored(event);
            return;
        }
        if (!inbox.owns(event)) return;
        if (mutations.isDeletedSource(userId, provider, event)) {
            inbox.ignored(event);
            return;
        }
        Long messageId = messages.saveSnapshot(userId, provider, workspaceName, event, snapshot, now);
        messages.addCategory(messageId, event, now);
        inbox.captured(event, messageId);
    }
}
