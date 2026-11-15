package com.pickip.capture.service;

import com.pickip.capture.domain.CapturedMessage;
import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

final class MessageCursorCodec {
    private MessageCursorCodec() {}

    static String encode(CapturedMessage message, Long userId, ReactionCategory category,
                         PlatformProvider provider) {
        String value = "v2|" + message.capturedAt() + "|" + message.id() + "|" + userId
                + "|" + scope(category) + "|" + scope(provider);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static Cursor decode(String encoded, Long userId, ReactionCategory category, PlatformProvider provider) {
        if (encoded == null) return null;
        if (encoded.isBlank() || encoded.length() > 256) throw invalid();
        try {
            String value = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            String[] parts = value.split("\\|", -1);
            if (parts.length != 6 || !"v2".equals(parts[0])) throw invalid();
            Instant capturedAt = Instant.parse(parts[1]);
            Long id = Long.valueOf(parts[2]);
            Long cursorUserId = Long.valueOf(parts[3]);
            if (id <= 0 || !cursorUserId.equals(userId)
                    || !parts[4].equals(scope(category)) || !parts[5].equals(scope(provider))) throw invalid();
            return new Cursor(capturedAt, id);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MESSAGE_CURSOR", "메시지 조회 커서가 올바르지 않습니다.");
    }

    private static String scope(Enum<?> value) { return value == null ? "-" : value.name(); }

    record Cursor(Instant capturedAt, Long id) {}
}
