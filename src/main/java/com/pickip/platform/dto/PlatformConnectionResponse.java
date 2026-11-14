package com.pickip.platform.dto;

import com.pickip.platform.domain.ConnectionStatus;
import com.pickip.platform.domain.PlatformConnection;
import com.pickip.platform.domain.PlatformProvider;
import java.time.Instant;

public record PlatformConnectionResponse(Long id, PlatformProvider provider, String workspaceId,
                                         String workspaceName, ConnectionStatus status,
                                         Instant connectedAt, Instant disconnectedAt,
                                         String errorCode, Instant errorAt) {
    public static PlatformConnectionResponse from(PlatformConnection connection) {
        return new PlatformConnectionResponse(connection.getId(), connection.getProvider(),
                connection.getExternalWorkspaceId(), connection.getExternalWorkspaceName(),
                connection.getStatus(), connection.getConnectedAt(), connection.getDisconnectedAt(),
                connection.getErrorCode(), connection.getErrorAt());
    }
}
