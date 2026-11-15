package com.pickip.capture.service;

import com.pickip.capture.domain.PendingCapture;
import com.pickip.capture.repository.CaptureInboxRepository;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.platform.domain.ConnectionStatus;
import com.pickip.platform.domain.PlatformConnection;
import com.pickip.platform.domain.PlatformInstallation;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.platform.repository.PlatformInstallationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class CaptureFailureService {
    private final CaptureInboxRepository inbox;
    private final PlatformInstallationRepository installations;
    private final PlatformConnectionRepository connections;

    public CaptureFailureService(CaptureInboxRepository inbox, PlatformInstallationRepository installations,
                                 PlatformConnectionRepository connections) {
        this.inbox = inbox;
        this.installations = installations;
        this.connections = connections;
    }

    @Transactional
    public void record(PendingCapture event, Long installationId, String attemptedCredential,
                       CaptureSourceException failure, Instant now) {
        if (!failure.isConnectionFailure() || installationId == null) {
            inbox.failed(event, failure.getErrorCode(), failure.isRetryable(), now, failure.getRetryAfter());
            return;
        }
        PlatformInstallation installation = installations.findByIdForUpdate(installationId).orElse(null);
        if (installation == null || installation.getStatus() == ConnectionStatus.DISCONNECTED
                || !installation.getEncryptedCredential().equals(attemptedCredential)) {
            inbox.failed(event, "STALE_CREDENTIAL", true, now);
            return;
        }
        String code = failure.getErrorCode();
        if (installation.getStatus() == ConnectionStatus.CONNECTED) {
            installation.markError(code, now);
        }
        List<PlatformConnection> affected = connections.findAllByInstallationId(installationId).stream()
                .filter(connection -> connection.getStatus() == ConnectionStatus.CONNECTED
                        || connection.getStatus() == ConnectionStatus.ERROR)
                .toList();
        affected.stream()
                .filter(connection -> connection.getStatus() == ConnectionStatus.CONNECTED)
                .forEach(connection -> connection.markError(code, now));
        inbox.parkConnections(affected.stream().map(PlatformConnection::getId).toList(), code);
        inbox.park(event, code);
    }

    @Transactional
    public void deferForConnection(PendingCapture event, Long installationId, Instant now) {
        PlatformInstallation installation = installations.findByIdForUpdate(installationId).orElse(null);
        if (installation == null || installation.getStatus() == ConnectionStatus.DISCONNECTED) {
            inbox.ignored(event);
            return;
        }
        PlatformConnection connection = connections.findById(event.connectionId()).orElse(null);
        if (connection == null || connection.getStatus() == ConnectionStatus.DISCONNECTED) {
            inbox.ignored(event);
        } else if (installation.getStatus() == ConnectionStatus.ERROR
                || connection.getStatus() == ConnectionStatus.ERROR) {
            String code = installation.getErrorCode() != null
                    ? installation.getErrorCode() : connection.getErrorCode();
            inbox.park(event, code == null ? "CONNECTION_ERROR" : code);
        } else {
            inbox.retryNow(event, now);
        }
    }
}
