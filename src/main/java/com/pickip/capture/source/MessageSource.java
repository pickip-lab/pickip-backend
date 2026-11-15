package com.pickip.capture.source;

import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.platform.domain.PlatformProvider;

public interface MessageSource {
    PlatformProvider provider();
    MessageSnapshot fetch(String token, String channelId, String messageId);
}
