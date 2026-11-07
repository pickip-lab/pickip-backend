package com.pickip.reaction.domain;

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
@Table(name = "reaction_rules")
public class ReactionRule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "connection_id", nullable = false)
    private Long connectionId;

    @Column(nullable = false, length = 100)
    private String emoji;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReactionCategory category;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ReactionRule() {}

    public ReactionRule(Long connectionId, String emoji, ReactionCategory category, Instant now) {
        this.connectionId = connectionId;
        this.emoji = emoji;
        this.category = category;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void change(String emoji, ReactionCategory category, Instant now) {
        this.emoji = emoji;
        this.category = category;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public Long getConnectionId() { return connectionId; }
    public String getEmoji() { return emoji; }
    public ReactionCategory getCategory() { return category; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
