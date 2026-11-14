package com.pickip.platform.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "platform_connections")
public class PlatformConnection {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private PlatformProvider provider;
    @Column(name = "external_workspace_id", nullable = false, length = 255)
    private String externalWorkspaceId;
    @Column(name = "external_workspace_name", nullable = false, length = 255)
    private String externalWorkspaceName;
    @Column(name = "external_user_id", nullable = false, length = 255)
    private String externalUserId;
    @Column(name = "installation_id", nullable = false)
    private Long installationId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private ConnectionStatus status;
    @Column(name = "connected_at", nullable = false)
    private Instant connectedAt;
    @Column(name = "disconnected_at")
    private Instant disconnectedAt;
    @Column(name = "error_code", length = 100)
    private String errorCode;
    @Column(name = "error_at")
    private Instant errorAt;

    protected PlatformConnection() {}

    public PlatformConnection(Long userId, PlatformProvider provider, ConnectedWorkspace workspace,
                              Long installationId, Instant now) {
        this.userId = userId;
        this.provider = provider;
        this.externalWorkspaceId = workspace.workspaceId();
        reconnect(workspace, installationId, now);
    }

    public void reconnect(ConnectedWorkspace workspace, Long installationId, Instant now) {
        this.externalWorkspaceName = workspace.workspaceName();
        this.externalUserId = workspace.userId();
        this.installationId = installationId;
        this.status = ConnectionStatus.CONNECTED;
        this.connectedAt = now;
        this.disconnectedAt = null;
        this.errorCode = null;
        this.errorAt = null;
    }

    public void markError(String code, Instant now) {
        this.status = ConnectionStatus.ERROR;
        this.errorCode = code;
        this.errorAt = now;
    }

    public void recover(Instant now) {
        this.status = ConnectionStatus.CONNECTED;
        this.connectedAt = now;
        this.errorCode = null;
        this.errorAt = null;
    }

    public void disconnect(Instant now) {
        this.status = ConnectionStatus.DISCONNECTED;
        this.disconnectedAt = now;
        this.errorCode = null;
        this.errorAt = null;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public PlatformProvider getProvider() { return provider; }
    public String getExternalWorkspaceId() { return externalWorkspaceId; }
    public String getExternalWorkspaceName() { return externalWorkspaceName; }
    public String getExternalUserId() { return externalUserId; }
    public Long getInstallationId() { return installationId; }
    public ConnectionStatus getStatus() { return status; }
    public Instant getConnectedAt() { return connectedAt; }
    public Instant getDisconnectedAt() { return disconnectedAt; }
    public String getErrorCode() { return errorCode; }
    public Instant getErrorAt() { return errorAt; }
}
