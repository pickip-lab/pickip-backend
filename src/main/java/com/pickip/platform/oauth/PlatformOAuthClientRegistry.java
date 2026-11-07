package com.pickip.platform.oauth;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class PlatformOAuthClientRegistry {
    private final Map<PlatformProvider, PlatformOAuthClient> clients;

    public PlatformOAuthClientRegistry(List<PlatformOAuthClient> implementations) {
        Map<PlatformProvider, PlatformOAuthClient> registered = new EnumMap<>(PlatformProvider.class);
        for (PlatformOAuthClient client : implementations) {
            if (registered.putIfAbsent(client.provider(), client) != null) {
                throw new IllegalStateException("중복된 플랫폼 OAuth 구현체: " + client.provider());
            }
        }
        this.clients = Map.copyOf(registered);
    }

    public PlatformOAuthClient get(PlatformProvider provider) {
        PlatformOAuthClient client = clients.get(provider);
        if (client == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_PLATFORM", "지원하지 않는 플랫폼입니다.");
        }
        return client;
    }
}
