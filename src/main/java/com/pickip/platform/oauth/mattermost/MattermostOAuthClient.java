package com.pickip.platform.oauth.mattermost;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.MattermostProperties;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.oauth.PlatformOAuthClient;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.CONFLICT;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
public class MattermostOAuthClient implements PlatformOAuthClient {
    private final MattermostProperties properties;
    private final RestClient client;
    private final String serverUrl;
    private final String serverName;

    public MattermostOAuthClient(MattermostProperties properties) {
        this.properties = properties;
        this.serverUrl = normalizeServerUrl(properties.serverUrl());
        URI server = URI.create(serverUrl);
        this.serverName = server.getHost();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override public PlatformProvider provider() { return PlatformProvider.MATTERMOST; }

    @Override
    public URI buildAuthorizationUri(String state) {
        return UriComponentsBuilder.fromUriString(serverUrl + "/oauth/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("state", state)
                .build().encode().toUri();
    }

    @Override
    public ConnectedWorkspace exchange(String code) {
        MattermostOAuthResponse grant = exchangeCode(code);
        if (grant == null || !"Bearer".equalsIgnoreCase(grant.tokenType())
                || blank(grant.accessToken())) throw invalidGrant();
        MattermostUserResponse user = currentUser(grant.accessToken(), false);
        if (!validUser(user) || user.bot()) throw invalidGrant();
        MattermostUserResponse bot = currentUser(properties.botToken(), true);
        if (!validUser(bot) || !bot.bot() || bot.id().equals(user.id())) {
            throw new ApiException(CONFLICT, "MATTERMOST_BOT_UNAVAILABLE",
                    "Mattermost 봇 토큰을 확인할 수 없습니다.");
        }
        return new ConnectedWorkspace(serverUrl, serverName, user.id(), properties.botToken());
    }

    private MattermostOAuthResponse exchangeCode(String code) {
        try {
            var form = new LinkedMultiValueMap<String, String>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            form.add("redirect_uri", properties.redirectUri());
            form.add("client_id", properties.clientId());
            form.add("client_secret", properties.clientSecret());
            return client.post().uri(serverUrl + "/oauth/access_token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(MattermostOAuthResponse.class);
        } catch (RestClientException exception) {
            throw invalidGrant();
        }
    }

    private MattermostUserResponse currentUser(String token, boolean botCredential) {
        try {
            return client.get().uri(serverUrl + "/api/v4/users/me")
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(MattermostUserResponse.class);
        } catch (RestClientResponseException exception) {
            if (botCredential && (exception.getStatusCode().value() == 401
                    || exception.getStatusCode().value() == 403)) {
                throw new ApiException(CONFLICT, "MATTERMOST_BOT_UNAVAILABLE",
                        "Mattermost 봇 토큰을 확인할 수 없습니다.");
            }
            throw invalidGrant();
        } catch (RestClientException exception) {
            throw invalidGrant();
        }
    }

    private boolean validUser(MattermostUserResponse user) {
        return user != null && !blank(user.id()) && user.id().length() <= 255 && user.deletedAt() == 0;
    }

    private String normalizeServerUrl(String value) {
        String normalized = value.strip().replaceAll("/+$", "");
        try {
            URI uri = URI.create(normalized);
            boolean secure = "https".equalsIgnoreCase(uri.getScheme());
            boolean local = "http".equalsIgnoreCase(uri.getScheme())
                    && ("localhost".equalsIgnoreCase(uri.getHost())
                    || "127.0.0.1".equals(uri.getHost()) || "::1".equals(uri.getHost()));
            if (!(secure || local)
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || normalized.length() > 255) {
                throw new IllegalArgumentException("Mattermost 서버 URL은 HTTP(S) 주소여야 합니다.");
            }
            return normalized;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Mattermost 서버 URL이 올바르지 않습니다.", exception);
        }
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }

    private ApiException invalidGrant() {
        return new ApiException(BAD_GATEWAY, "MATTERMOST_OAUTH_ERROR",
                "Mattermost 서버 연결 결과를 확인하지 못했습니다.");
    }
}
