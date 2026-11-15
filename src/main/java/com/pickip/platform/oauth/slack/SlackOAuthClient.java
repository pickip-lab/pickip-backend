package com.pickip.platform.oauth.slack;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.SlackProperties;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.oauth.PlatformOAuthClient;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import java.time.Duration;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import java.net.URI;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;

@Component
public class SlackOAuthClient implements PlatformOAuthClient {
    private final SlackProperties properties;
    private final RestClient restClient;

    public SlackOAuthClient(SlackProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override public PlatformProvider provider() { return PlatformProvider.SLACK; }

    @Override
    public URI buildAuthorizationUri(String state) {
        return UriComponentsBuilder.fromUriString(properties.authorizationUri())
                .queryParam("client_id", properties.clientId())
                .queryParam("scope", properties.botScopes())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("state", state).build().encode().toUri();
    }

    @Override
    public ConnectedWorkspace exchange(String code) {
        try {
            var form = new LinkedMultiValueMap<String, String>();
            form.add("code", code);
            form.add("redirect_uri", properties.redirectUri());
            SlackOAuthResponse response = restClient.post()
                    .uri(properties.tokenUri())
                    .headers(headers -> headers.setBasicAuth(properties.clientId(), properties.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(SlackOAuthResponse.class);
            if (response == null || !response.ok() || response.enterpriseInstall()
                    || !"bot".equals(response.tokenType()) || blank(response.accessToken())
                    || response.team() == null || blank(response.team().id())
                    || response.authedUser() == null || blank(response.authedUser().id())
                    || response.team().id().length() > 255 || response.authedUser().id().length() > 255
                    || (!blank(response.team().name()) && response.team().name().length() > 255)) {
                throw new ApiException(BAD_GATEWAY, "SLACK_OAUTH_ERROR", "Slack Workspace 연결 결과가 올바르지 않습니다.");
            }
            return new ConnectedWorkspace(response.team().id(),
                    blank(response.team().name()) ? response.team().id() : response.team().name(),
                    response.authedUser().id(), response.accessToken());
        } catch (RestClientException exception) {
            throw new ApiException(BAD_GATEWAY, "SLACK_OAUTH_ERROR", "Slack OAuth 서버와 통신하지 못했습니다.");
        }
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }
}
