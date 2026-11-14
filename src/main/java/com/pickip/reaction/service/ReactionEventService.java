package com.pickip.reaction.service;

import com.pickip.auth.domain.UserStatus;
import com.pickip.auth.repository.UserRepository;
import com.pickip.platform.domain.ConnectionStatus;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.platform.repository.PlatformInstallationRepository;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.repository.ReactionEventInboxRepository;
import com.pickip.reaction.repository.ReactionRuleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class ReactionEventService {
    private final ReactionEventInboxRepository inbox;
    private final PlatformInstallationRepository installations;
    private final PlatformConnectionRepository connections;
    private final ReactionRuleRepository rules;
    private final UserRepository users;
    private final Clock clock;

    public ReactionEventService(ReactionEventInboxRepository inbox,
                                PlatformInstallationRepository installations,
                                PlatformConnectionRepository connections,
                                ReactionRuleRepository rules, UserRepository users, Clock clock) {
        this.inbox = inbox;
        this.installations = installations;
        this.connections = connections;
        this.rules = rules;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public void accept(ReactionEvent event) {
        Long eventId = inbox.claim(event, clock.instant());
        if (eventId == null || !event.messageTarget()) return;

        installations.findForUpdate(event.provider(), event.workspaceId())
                .filter(installation -> installation.getStatus() == ConnectionStatus.CONNECTED
                        || installation.getStatus() == ConnectionStatus.ERROR)
                .ifPresent(installation -> connections.findByProviderAndExternalWorkspaceIdAndExternalUserIdAndStatusIn(
                                event.provider(), event.workspaceId(), event.actorUserId(),
                                List.of(ConnectionStatus.CONNECTED, ConnectionStatus.ERROR))
                        .filter(connection -> connection.getInstallationId().equals(installation.getId()))
                        .filter(connection -> users.findById(connection.getUserId())
                                .filter(user -> user.getStatus() == UserStatus.ACTIVE).isPresent())
                        .ifPresent(connection -> rules.findByConnectionIdAndEmoji(connection.getId(), event.emoji())
                                .ifPresent(rule -> {
                                    if (installation.getStatus() == ConnectionStatus.ERROR
                                            || connection.getStatus() == ConnectionStatus.ERROR) {
                                        inbox.markWaiting(eventId, connection.getId(), rule.getCategory());
                                    } else {
                                        inbox.markPending(eventId, connection.getId(), rule.getCategory());
                                    }
                                })));
    }
}
