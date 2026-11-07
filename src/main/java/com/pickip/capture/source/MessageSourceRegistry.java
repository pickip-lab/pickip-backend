package com.pickip.capture.source;

import com.pickip.platform.domain.PlatformProvider;
import org.springframework.stereotype.Component;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class MessageSourceRegistry {
    private final Map<PlatformProvider, MessageSource> sources;

    public MessageSourceRegistry(List<MessageSource> implementations) {
        Map<PlatformProvider, MessageSource> registered = new EnumMap<>(PlatformProvider.class);
        for (MessageSource source : implementations) {
            if (registered.putIfAbsent(source.provider(), source) != null) {
                throw new IllegalStateException("중복된 플랫폼 메시지 소스: " + source.provider());
            }
        }
        this.sources = Map.copyOf(registered);
    }

    public MessageSource get(PlatformProvider provider) {
        MessageSource source = sources.get(provider);
        if (source == null) throw new IllegalStateException("지원하지 않는 메시지 소스: " + provider);
        return source;
    }
}
