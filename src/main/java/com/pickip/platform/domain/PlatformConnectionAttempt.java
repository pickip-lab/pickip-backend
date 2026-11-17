package com.pickip.platform.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "platform_connection_attempts")
public class PlatformConnectionAttempt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private PlatformProvider provider;
    @Column(name = "state_hash", nullable = false, length = 64)
    private String stateHash;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "consumed_at")
    private Instant consumedAt;
    @Column(name = "claimed_at")
    private Instant claimedAt;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "return_uri", nullable = false, length = 2048)
    private String returnUri;

    protected PlatformConnectionAttempt() {}

    public PlatformConnectionAttempt(Long userId, PlatformProvider provider, String stateHash,
                                     Instant expiresAt, Instant createdAt, String returnUri) {
        this.userId = userId;
        this.provider = provider;
        this.stateHash = stateHash;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
        this.returnUri = returnUri;
    }

    public boolean canConsumeAt(Instant now) {
        return claimedAt == null && consumedAt == null && now.isBefore(expiresAt);
    }

    public void claim(Instant now) { this.claimedAt = now; }
    public boolean canFinalizeAt(Instant now) {
        return claimedAt != null && consumedAt == null && now.isBefore(expiresAt);
    }

    public void consume(Instant now) { this.consumedAt = now; }
    public Long getUserId() { return userId; }
    public PlatformProvider getProvider() { return provider; }
    public String getReturnUri() { return returnUri; }
}
