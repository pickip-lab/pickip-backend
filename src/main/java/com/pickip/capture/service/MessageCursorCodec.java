package com.pickip.capture.service;

import com.pickip.capture.domain.CapturedMessage;
import com.pickip.common.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

final class MessageCursorCodec {
    private MessageCursorCodec() {}

    static String encode(CapturedMessage message) {
        String value = message.capturedAt() + "|" + message.id();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static Cursor decode(String encoded) {
        if (encoded == null) return null;
        if (encoded.isBlank() || encoded.length() > 256) throw invalid();
        try {
            String value = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            String[] parts = value.split("\\|", -1);
            if (parts.length != 2) throw invalid();
            Instant capturedAt = Instant.parse(parts[0]);
            Long id = Long.valueOf(parts[1]);
            if (id <= 0) throw invalid();
            return new Cursor(capturedAt, id);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MESSAGE_CURSOR", "메시지 조회 커서가 올바르지 않습니다.");
    }

    record Cursor(Instant capturedAt, Long id) {}
}
