package com.pickip.webhook.slack;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.SlackProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;

@Component
public class SlackSignatureVerifier {
    private static final long MAX_CLOCK_SKEW_SECONDS = 300;
    private final byte[] signingSecret;
    private final Clock clock;

    public SlackSignatureVerifier(SlackProperties properties, Clock clock) {
        this.signingSecret = properties.signingSecret().getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    public void verify(String timestamp, String signature, byte[] rawBody) {
        if (timestamp == null || !timestamp.matches("[0-9]{1,12}") || signature == null
                || signature.length() != 67 || !signature.startsWith("v0=")) {
            throw invalidSignature();
        }
        long seconds = Long.parseLong(timestamp);
        if (Math.abs(clock.instant().getEpochSecond() - seconds) > MAX_CLOCK_SKEW_SECONDS) {
            throw invalidSignature();
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingSecret, "HmacSHA256"));
            mac.update(("v0:" + timestamp + ":").getBytes(StandardCharsets.UTF_8));
            byte[] digest = mac.doFinal(rawBody);
            byte[] expected = ("v0=" + HexFormat.of().formatHex(digest)).getBytes(StandardCharsets.US_ASCII);
            if (!MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII))) {
                throw invalidSignature();
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Slack 요청 서명을 검증할 수 없습니다.", exception);
        }
    }

    private ApiException invalidSignature() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SLACK_SIGNATURE", "Slack 요청 서명이 올바르지 않습니다.");
    }
}
