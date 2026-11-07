package com.pickip.reaction.emoji;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class ReactionEmojiNormalizerRegistry {
    private final Map<PlatformProvider, ReactionEmojiNormalizer> normalizers;

    public ReactionEmojiNormalizerRegistry(List<ReactionEmojiNormalizer> implementations) {
        Map<PlatformProvider, ReactionEmojiNormalizer> registered = new EnumMap<>(PlatformProvider.class);
        for (ReactionEmojiNormalizer normalizer : implementations) {
            if (registered.putIfAbsent(normalizer.provider(), normalizer) != null) {
                throw new IllegalStateException("중복된 플랫폼 이모지 처리기: " + normalizer.provider());
            }
        }
        this.normalizers = Map.copyOf(registered);
    }

    public String normalize(PlatformProvider provider, String emoji) {
        ReactionEmojiNormalizer normalizer = normalizers.get(provider);
        if (normalizer == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_PLATFORM_RULE",
                    "이 플랫폼의 Reaction Rule은 아직 지원하지 않습니다.");
        }
        return normalizer.normalize(emoji);
    }
}
