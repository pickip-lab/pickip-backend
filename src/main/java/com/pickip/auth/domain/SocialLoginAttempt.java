package com.pickip.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "social_login_attempts")
public class SocialLoginAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialProvider provider;

    @Column(name = "state_hash", nullable = false, length = 64)
    private String stateHash;

    @Column(name = "code_challenge", nullable = false, length = 128)
    private String codeChallenge;

    @Column(name = "app_redirect_uri", nullable = false, length = 2048)
    private String appRedirectUri;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "exchange_code_hash", length = 64)
    private String exchangeCodeHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "claimed_at")
    private Instant claimedAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SocialLoginAttempt() {
    }

    public SocialLoginAttempt(SocialProvider provider, String stateHash, String codeChallenge,
                              String appRedirectUri, Instant expiresAt, Instant createdAt) {
        this.provider = provider;
        this.stateHash = stateHash;
        this.codeChallenge = codeChallenge;
        this.appRedirectUri = appRedirectUri;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public boolean canCompleteAt(Instant now) {
        return claimedAt == null && completedAt == null && expiresAt.isAfter(now);
    }

    public void claim(Instant now) { this.claimedAt = now; }

    public boolean canFinalizeAt(Instant now) {
        return claimedAt != null && completedAt == null && expiresAt.isAfter(now);
    }

    public void complete(Long userId, String exchangeCodeHash, Instant exchangeExpiresAt, Instant now) {
        this.userId = userId;
        this.exchangeCodeHash = exchangeCodeHash;
        this.expiresAt = exchangeExpiresAt;
        this.completedAt = now;
    }

    public boolean canConsumeAt(Instant now) {
        return completedAt != null && consumedAt == null && expiresAt.isAfter(now);
    }

    public void consume(Instant now) {
        this.consumedAt = now;
    }

    public Long getId() { return id; }
    public SocialProvider getProvider() { return provider; }
    public String getCodeChallenge() { return codeChallenge; }
    public String getAppRedirectUri() { return appRedirectUri; }
    public Long getUserId() { return userId; }
}
