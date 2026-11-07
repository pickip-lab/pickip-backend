package com.pickip.reaction.service;

import com.pickip.auth.service.AuthService;
import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformConnection;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.reaction.domain.ReactionCategory;
import com.pickip.reaction.domain.ReactionRule;
import com.pickip.reaction.emoji.ReactionEmojiNormalizerRegistry;
import com.pickip.reaction.repository.ReactionRuleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.util.List;

@Service
public class ReactionRuleService {
    private final AuthService auth;
    private final PlatformConnectionRepository connections;
    private final ReactionRuleRepository rules;
    private final ReactionEmojiNormalizerRegistry normalizers;
    private final Clock clock;

    public ReactionRuleService(AuthService auth, PlatformConnectionRepository connections,
                               ReactionRuleRepository rules, ReactionEmojiNormalizerRegistry normalizers, Clock clock) {
        this.auth = auth;
        this.connections = connections;
        this.rules = rules;
        this.normalizers = normalizers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ReactionRule> list(Long userId, Long connectionId) {
        requireOwnedConnection(userId, connectionId);
        return rules.findAllByConnectionIdOrderByIdAsc(connectionId);
    }

    @Transactional
    public ReactionRule create(Long userId, Long connectionId, String emoji, ReactionCategory category) {
        PlatformConnection connection = requireOwnedConnection(userId, connectionId);
        String key = normalizers.normalize(connection.getProvider(), emoji);
        ensureUnique(connectionId, key, null);
        try {
            return rules.saveAndFlush(new ReactionRule(connectionId, key, category, clock.instant()));
        } catch (DataIntegrityViolationException exception) {
            throw duplicateRule();
        }
    }

    @Transactional
    public ReactionRule update(Long userId, Long connectionId, Long ruleId,
                               String emoji, ReactionCategory category) {
        PlatformConnection connection = requireOwnedConnection(userId, connectionId);
        ReactionRule rule = requireRule(connectionId, ruleId);
        String key = normalizers.normalize(connection.getProvider(), emoji);
        ensureUnique(connectionId, key, ruleId);
        rule.change(key, category, clock.instant());
        try {
            rules.flush();
        } catch (DataIntegrityViolationException exception) {
            throw duplicateRule();
        }
        return rule;
    }

    @Transactional
    public void delete(Long userId, Long connectionId, Long ruleId) {
        requireOwnedConnection(userId, connectionId);
        rules.delete(requireRule(connectionId, ruleId));
    }

    private PlatformConnection requireOwnedConnection(Long userId, Long connectionId) {
        auth.getUser(userId);
        return connections.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONNECTION_NOT_FOUND",
                        "연결을 찾을 수 없습니다."));
    }

    private ReactionRule requireRule(Long connectionId, Long ruleId) {
        return rules.findByIdAndConnectionId(ruleId, connectionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REACTION_RULE_NOT_FOUND",
                        "Reaction Rule을 찾을 수 없습니다."));
    }

    private void ensureUnique(Long connectionId, String emoji, Long currentRuleId) {
        rules.findByConnectionIdAndEmoji(connectionId, emoji)
                .filter(existing -> !existing.getId().equals(currentRuleId))
                .ifPresent(existing -> { throw duplicateRule(); });
    }

    private ApiException duplicateRule() {
        return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_REACTION_RULE",
                "이 연결에는 같은 Emoji의 규칙이 이미 있습니다.");
    }
}
