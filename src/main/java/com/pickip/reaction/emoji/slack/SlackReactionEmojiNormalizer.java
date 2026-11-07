package com.pickip.reaction.emoji.slack;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.emoji.ReactionEmojiNormalizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.regex.Pattern;

@Component
public class SlackReactionEmojiNormalizer implements ReactionEmojiNormalizer {
    private static final Pattern SLACK_REACTION = Pattern.compile(
            "^(?=.{1,100}$)[a-z0-9_+\\-]+(?:::skin-tone-[2-6])?$");

    @Override public PlatformProvider provider() { return PlatformProvider.SLACK; }

    @Override
    public String normalize(String emoji) {
        if (emoji == null || !SLACK_REACTION.matcher(emoji).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REACTION_EMOJI",
                    "Slack Reaction 이름 형식이 올바르지 않습니다. 예: white_check_mark, thumbsup::skin-tone-2");
        }
        return emoji;
    }
}
