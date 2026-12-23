package com.pickip.platform.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "platform_installations")
public class PlatformInstallation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private PlatformProvider provider;
    @Column(name = "external_workspace_id", nullable = false, length = 255)
    private String externalWorkspaceId;
    @Column(name = "external_workspace_name", nullable = false, length = 255)
    private String externalWorkspaceName;
    @Column(name = "encrypted_credential", nullable = false, columnDefinition = "text")
    private String encryptedCredential;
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

    protected PlatformInstallation() {}

    public PlatformInstallation(PlatformProvider provider, ConnectedWorkspace workspace,
                                String encryptedCredential, Instant now) {
        this.provider = provider;
        this.externalWorkspaceId = workspace.workspaceId();
        reconnect(workspace, encryptedCredential, now);
    }

    public void reconnect(ConnectedWorkspace workspace, String encryptedCredential, Instant now) {
        this.externalWorkspaceName = workspace.workspaceName();
        this.encryptedCredential = encryptedCredential;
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

    public void deactivate(Instant now) {
        this.status = ConnectionStatus.DISCONNECTED;
        this.encryptedCredential = "";
        this.disconnectedAt = now;
        this.errorCode = null;
        this.errorAt = null;
    }

    public Long getId() { return id; }
    public PlatformProvider getProvider() { return provider; }
    public String getExternalWorkspaceId() { return externalWorkspaceId; }
    public String getExternalWorkspaceName() { return externalWorkspaceName; }
    public ConnectionStatus getStatus() { return status; }
    public String getEncryptedCredential() { return encryptedCredential; }
    public String getErrorCode() { return errorCode; }
    public Instant getErrorAt() { return errorAt; }
}
