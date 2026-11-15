package com.pickip.reaction.emoji.mattermost;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.emoji.ReactionEmojiNormalizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class MattermostReactionEmojiNormalizer implements ReactionEmojiNormalizer {
    private static final Pattern NAME = Pattern.compile("[a-z0-9_+\\-]{1,100}");

    @Override public PlatformProvider provider() { return PlatformProvider.MATTERMOST; }

    @Override
    public String normalize(String emoji) {
        if (emoji == null || !NAME.matcher(emoji).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REACTION_EMOJI",
                    "Mattermost Reaction 이름 형식이 올바르지 않습니다. 예: white_check_mark");
        }
        return emoji;
    }
}
