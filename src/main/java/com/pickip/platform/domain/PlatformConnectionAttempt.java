package com.pickip.platform.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.List;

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
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private ConnectionFlow flow = ConnectionFlow.DIRECT;
    @Column(name = "discord_user_id", length = 20)
    private String discordUserId;
    @Column(name = "discord_guild_ids", columnDefinition = "text")
    private String discordGuildIds;
    @Column(name = "selected_discord_guild_id", length = 20)
    private String selectedDiscordGuildId;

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

    public static PlatformConnectionAttempt discordChoice(Long userId, String stateHash, Instant expiresAt,
                                                          Instant createdAt, String returnUri) {
        var attempt = new PlatformConnectionAttempt(userId, PlatformProvider.DISCORD, stateHash,
                expiresAt, createdAt, returnUri);
        attempt.flow = ConnectionFlow.DISCORD_CHOICE;
        return attempt;
    }

    public boolean canConsumeAt(Instant now) {
        return claimedAt == null && consumedAt == null && now.isBefore(expiresAt);
    }

    public void claim(Instant now) { this.claimedAt = now; }
    public boolean canFinalizeAt(Instant now) {
        return claimedAt != null && consumedAt == null && now.isBefore(expiresAt);
    }

    public boolean canChooseDiscordModeAt(Instant now) {
        return flow == ConnectionFlow.DISCORD_CHOICE && canConsumeAt(now);
    }

    public void chooseDiscordMode(boolean member, String oauthStateHash, Instant expiresAt) {
        flow = member ? ConnectionFlow.DISCORD_MEMBER : ConnectionFlow.DIRECT;
        stateHash = oauthStateHash;
        this.expiresAt = expiresAt;
    }

    public void prepareDiscordSelection(String userId, List<String> guildIds, String selectionHash, Instant expiresAt) {
        discordUserId = userId;
        discordGuildIds = String.join(",", guildIds);
        stateHash = selectionHash;
        this.expiresAt = expiresAt;
    }

    public boolean canSelectDiscordGuildAt(Instant now) {
        return flow == ConnectionFlow.DISCORD_MEMBER && canFinalizeAt(now)
                && discordUserId != null && selectedDiscordGuildId == null;
    }

    public List<String> getDiscordGuildIds() {
        return discordGuildIds == null || discordGuildIds.isEmpty()
                ? List.of() : List.of(discordGuildIds.split(","));
    }

    public void selectDiscordGuild(String guildId) { selectedDiscordGuildId = guildId; }
    public void releaseDiscordGuildSelection() { selectedDiscordGuildId = null; }

    public void consume(Instant now) {
        this.consumedAt = now;
        this.discordUserId = null;
        this.discordGuildIds = null;
        this.selectedDiscordGuildId = null;
    }
    public Long getUserId() { return userId; }
    public PlatformProvider getProvider() { return provider; }
    public String getReturnUri() { return returnUri; }
    public ConnectionFlow getFlow() { return flow; }
    public String getDiscordUserId() { return discordUserId; }
    public String getSelectedDiscordGuildId() { return selectedDiscordGuildId; }
}
