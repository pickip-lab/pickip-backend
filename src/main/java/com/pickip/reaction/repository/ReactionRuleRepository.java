package com.pickip.reaction.repository;

import com.pickip.reaction.domain.ReactionRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ReactionRuleRepository extends JpaRepository<ReactionRule, Long> {
    List<ReactionRule> findAllByConnectionIdOrderByIdAsc(Long connectionId);
    Optional<ReactionRule> findByIdAndConnectionId(Long id, Long connectionId);
    Optional<ReactionRule> findByConnectionIdAndEmoji(Long connectionId, String emoji);
}
