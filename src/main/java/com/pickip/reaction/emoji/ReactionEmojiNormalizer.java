package com.pickip.reaction.emoji;

import com.pickip.platform.domain.PlatformProvider;

public interface ReactionEmojiNormalizer {
    PlatformProvider provider();
    String normalize(String emoji);
}
