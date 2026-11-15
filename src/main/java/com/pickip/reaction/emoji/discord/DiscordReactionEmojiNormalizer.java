package com.pickip.reaction.emoji.discord;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.emoji.ReactionEmojiNormalizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.regex.Pattern;

@Component
public class DiscordReactionEmojiNormalizer implements ReactionEmojiNormalizer {
    private static final Pattern CUSTOM = Pattern.compile("custom:[0-9]{1,20}");

    @Override public PlatformProvider provider() { return PlatformProvider.DISCORD; }

    @Override
    public String normalize(String emoji) {
        if (emoji == null || emoji.isBlank()) throw invalidEmoji();
        String normalized = Normalizer.normalize(emoji, Normalizer.Form.NFC)
                .replace("\uFE0F", "").replace("\uFE0E", "");
        if (CUSTOM.matcher(normalized).matches()) return normalized;
        if (normalized.length() > 100 || normalized.codePoints().noneMatch(Character::isEmoji)
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw invalidEmoji();
        }
        return normalized;
    }

    private ApiException invalidEmoji() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REACTION_EMOJI",
                "Discord 이모지 문자 또는 custom:<이모지 ID> 형식을 사용하세요.");
    }
}
