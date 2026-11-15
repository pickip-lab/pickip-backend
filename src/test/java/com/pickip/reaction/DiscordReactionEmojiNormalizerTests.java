package com.pickip.reaction;

import com.pickip.common.exception.ApiException;
import com.pickip.reaction.emoji.discord.DiscordReactionEmojiNormalizer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscordReactionEmojiNormalizerTests {
    private final DiscordReactionEmojiNormalizer normalizer = new DiscordReactionEmojiNormalizer();

    @Test
    void normalizesUnicodeVariantsAndCustomEmojiIds() {
        assertThat(normalizer.normalize("✅\uFE0F")).isEqualTo("✅");
        assertThat(normalizer.normalize("custom:12345678901234567890"))
                .isEqualTo("custom:12345678901234567890");
    }

    @Test
    void rejectsNamesAndMalformedCustomIds() {
        assertThatThrownBy(() -> normalizer.normalize("white_check_mark"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> normalizer.normalize("custom:abc"))
                .isInstanceOf(ApiException.class);
    }
}
