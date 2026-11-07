package com.pickip.webhook.slack;

import com.pickip.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks/slack")
public class SlackEventController {
    private static final int MAX_BODY_BYTES = 1024 * 1024;
    private final SlackSignatureVerifier verifier;
    private final SlackEventService service;

    public SlackEventController(SlackSignatureVerifier verifier, SlackEventService service) {
        this.verifier = verifier;
        this.service = service;
    }

    @PostMapping("/events")
    public ResponseEntity<String> events(@RequestHeader(value = "X-Slack-Request-Timestamp", required = false) String timestamp,
                                         @RequestHeader(value = "X-Slack-Signature", required = false) String signature,
                                         @RequestBody byte[] rawBody) {
        if (rawBody.length > MAX_BODY_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "SLACK_EVENT_TOO_LARGE",
                    "Slack 이벤트 요청이 너무 큽니다.");
        }
        verifier.verify(timestamp, signature, rawBody);
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(service.accept(rawBody));
    }
}
