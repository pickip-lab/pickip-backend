package com.pickip.capture.service;

import com.pickip.auth.domain.UserStatus;
import com.pickip.auth.repository.UserRepository;
import com.pickip.capture.domain.PendingCapture;
import com.pickip.capture.repository.CaptureInboxRepository;
import com.pickip.capture.repository.CapturedMessageMutationRepository;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.MessageSourceRegistry;
import com.pickip.platform.domain.ConnectionStatus;
import com.pickip.platform.domain.PlatformConnection;
import com.pickip.platform.domain.PlatformInstallation;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.platform.repository.PlatformInstallationRepository;
import com.pickip.platform.service.CredentialCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;

@Service
public class CaptureCoordinator {
    private static final Logger log = LoggerFactory.getLogger(CaptureCoordinator.class);
    private final CaptureInboxRepository inbox;
    private final CapturedMessageMutationRepository mutations;
    private final CapturePersistenceService persistence;
    private final PlatformConnectionRepository connections;
    private final PlatformInstallationRepository installations;
    private final UserRepository users;
    private final CredentialCipher cipher;
    private final MessageSourceRegistry sources;
    private final Clock clock;

    public CaptureCoordinator(CaptureInboxRepository inbox, CapturedMessageMutationRepository mutations,
                              CapturePersistenceService persistence,
                              PlatformConnectionRepository connections, PlatformInstallationRepository installations,
                              UserRepository users, CredentialCipher cipher, MessageSourceRegistry sources, Clock clock) {
        this.inbox = inbox;
        this.mutations = mutations;
        this.persistence = persistence;
        this.connections = connections;
        this.installations = installations;
        this.users = users;
        this.cipher = cipher;
        this.sources = sources;
        this.clock = clock;
    }

    public boolean processNext() {
        inbox.failExhaustedLeases(clock.instant());
        Optional<PendingCapture> claimed = inbox.claim(clock.instant());
        if (claimed.isEmpty()) return false;
        PendingCapture event = claimed.get();
        try {
            Optional<PlatformConnection> active = connections.findById(event.connectionId())
                    .filter(connection -> connection.getStatus() == ConnectionStatus.CONNECTED)
                    .filter(connection -> connection.getProvider() == PlatformProvider.SLACK)
                    .filter(connection -> connection.getExternalWorkspaceId().equals(event.workspaceId()))
                    .filter(connection -> users.findById(connection.getUserId())
                            .filter(user -> user.getStatus() == UserStatus.ACTIVE).isPresent());
            if (active.isEmpty()) {
                inbox.ignored(event);
                return true;
            }
            PlatformConnection connection = active.get();
            Optional<PlatformInstallation> installed = installations.findById(connection.getInstallationId())
                    .filter(installation -> installation.getStatus() == ConnectionStatus.CONNECTED)
                    .filter(installation -> installation.getProvider() == PlatformProvider.SLACK)
                    .filter(installation -> installation.getExternalWorkspaceId().equals(event.workspaceId()));
            if (installed.isEmpty()) {
                inbox.ignored(event);
                return true;
            }
            if (mutations.isDeletedSource(connection.getUserId(), connection.getProvider(), event)) {
                inbox.ignored(event);
                return true;
            }
            String token = cipher.decrypt(installed.get().getEncryptedCredential());
            var snapshot = sources.get(connection.getProvider()).fetch(token, event.channelId(), event.messageTs());
            persistence.capture(event, connection.getUserId(), connection.getProvider(),
                    connection.getExternalWorkspaceName(), snapshot, clock.instant());
        } catch (CaptureSourceException exception) {
            inbox.failed(event, exception.getErrorCode(), exception.isRetryable(), clock.instant());
            log.warn("Message capture failed for inbox event {}: {}", event.eventId(), exception.getErrorCode());
        } catch (RuntimeException exception) {
            inbox.failed(event, "CAPTURE_ERROR", true, clock.instant());
            log.warn("Message capture failed for inbox event {}", event.eventId(), exception);
        }
        return true;
    }
}
