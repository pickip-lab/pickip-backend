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
    private final CaptureFailureService failures;
    private final PlatformConnectionRepository connections;
    private final PlatformInstallationRepository installations;
    private final UserRepository users;
    private final CredentialCipher cipher;
    private final MessageSourceRegistry sources;
    private final Clock clock;

    public CaptureCoordinator(CaptureInboxRepository inbox, CapturedMessageMutationRepository mutations,
                              CapturePersistenceService persistence, CaptureFailureService failures,
                              PlatformConnectionRepository connections, PlatformInstallationRepository installations,
                              UserRepository users, CredentialCipher cipher, MessageSourceRegistry sources, Clock clock) {
        this.inbox = inbox;
        this.mutations = mutations;
        this.persistence = persistence;
        this.failures = failures;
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
        Long attemptedInstallationId = null;
        String attemptedCredential = null;
        try {
            Optional<PlatformConnection> assigned = connections.findById(event.connectionId())
                    .filter(connection -> connection.getProvider() == PlatformProvider.SLACK)
                    .filter(connection -> connection.getExternalWorkspaceId().equals(event.workspaceId()))
                    .filter(connection -> users.findById(connection.getUserId())
                            .filter(user -> user.getStatus() == UserStatus.ACTIVE).isPresent());
            if (assigned.isEmpty() || assigned.get().getStatus() == ConnectionStatus.DISCONNECTED) {
                inbox.ignored(event);
                return true;
            }
            PlatformConnection connection = assigned.get();
            if (connection.getStatus() == ConnectionStatus.ERROR) {
                failures.deferForConnection(event, connection.getInstallationId(), clock.instant());
                return true;
            }
            Optional<PlatformInstallation> installed = installations.findById(connection.getInstallationId())
                    .filter(installation -> installation.getProvider() == PlatformProvider.SLACK)
                    .filter(installation -> installation.getExternalWorkspaceId().equals(event.workspaceId()));
            if (installed.isEmpty() || installed.get().getStatus() == ConnectionStatus.DISCONNECTED) {
                inbox.ignored(event);
                return true;
            }
            if (installed.get().getStatus() == ConnectionStatus.ERROR) {
                failures.deferForConnection(event, installed.get().getId(), clock.instant());
                return true;
            }
            if (mutations.isDeletedSource(connection.getUserId(), connection.getProvider(), event)) {
                inbox.ignored(event);
                return true;
            }
            attemptedInstallationId = installed.get().getId();
            attemptedCredential = installed.get().getEncryptedCredential();
            String token = cipher.decrypt(attemptedCredential);
            var snapshot = sources.get(connection.getProvider()).fetch(token, event.channelId(), event.messageTs());
            persistence.capture(event, connection.getUserId(), connection.getProvider(),
                    connection.getExternalWorkspaceName(), snapshot, clock.instant());
        } catch (CaptureSourceException exception) {
            failures.record(event, attemptedInstallationId, attemptedCredential, exception, clock.instant());
            log.warn("Message capture failed for inbox event {}: {}", event.eventId(), exception.getErrorCode());
        } catch (RuntimeException exception) {
            inbox.failed(event, "CAPTURE_ERROR", true, clock.instant());
            log.warn("Message capture failed for inbox event {}", event.eventId(), exception);
        }
        return true;
    }
}
