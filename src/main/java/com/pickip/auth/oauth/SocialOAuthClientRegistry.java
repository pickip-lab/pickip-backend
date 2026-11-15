package com.pickip.auth.oauth;

import com.pickip.auth.domain.SocialProvider;
import com.pickip.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class SocialOAuthClientRegistry {

    private final Map<SocialProvider, SocialOAuthClient> clients;

    public SocialOAuthClientRegistry(List<SocialOAuthClient> clients) {
        EnumMap<SocialProvider, SocialOAuthClient> mappedClients = new EnumMap<>(SocialProvider.class);
        for (SocialOAuthClient client : clients) {
            if (mappedClients.putIfAbsent(client.provider(), client) != null) {
                throw new IllegalStateException("중복된 소셜 OAuth 구현체: " + client.provider());
            }
        }
        this.clients = Map.copyOf(mappedClients);
    }

    public SocialOAuthClient get(SocialProvider provider) {
        SocialOAuthClient client = clients.get(provider);
        if (client == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_SOCIAL_PROVIDER", "아직 지원하지 않는 소셜 로그인 제공자입니다.");
        }
        return client;
    }
}
