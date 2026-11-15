package com.pickip.auth.oauth.kakao;

import com.pickip.auth.config.KakaoOAuthProperties;
import com.pickip.auth.domain.SocialProvider;
import com.pickip.auth.oauth.SocialOAuthClient;
import com.pickip.auth.oauth.SocialProfile;
import com.pickip.common.exception.ApiException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import java.time.Duration;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;

@Component
public class KakaoOAuthClient implements SocialOAuthClient {

    private final KakaoOAuthProperties properties;
    private final RestClient restClient;

    public KakaoOAuthClient(KakaoOAuthProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public SocialProvider provider() {
        return SocialProvider.KAKAO;
    }

    @Override
    public URI buildAuthorizationUri(String state) {
        return UriComponentsBuilder.fromUriString(properties.authorizationUri())
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("response_type", "code")
                .queryParam("state", state)
                .build()
                .encode()
                .toUri();
    }

    @Override
    public SocialProfile fetchProfile(String authorizationCode) {
        try {
            KakaoTokenResponse token = exchangeToken(authorizationCode);
            KakaoUserResponse user = restClient.get()
                    .uri(properties.userInfoUri())
                    .headers(headers -> headers.setBearerAuth(token.accessToken()))
                    .retrieve()
                    .body(KakaoUserResponse.class);
            if (user == null || user.id() == null) {
                throw providerError("카카오 사용자 정보를 확인할 수 없습니다.");
            }
            KakaoUserResponse.KakaoAccount account = user.kakaoAccount();
            KakaoUserResponse.Profile profile = account == null ? null : account.profile();
            return new SocialProfile(
                    user.id().toString(),
                    account == null ? null : account.email(),
                    profile == null ? null : profile.nickname(),
                    profile == null ? null : profile.profileImageUrl()
            );
        } catch (RestClientException exception) {
            throw providerError("카카오 로그인 서버와 통신하지 못했습니다.");
        }
    }

    private KakaoTokenResponse exchangeToken(String authorizationCode) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        form.add("redirect_uri", properties.redirectUri());
        form.add("code", authorizationCode);

        KakaoTokenResponse token = restClient.post()
                .uri(properties.tokenUri())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(KakaoTokenResponse.class);
        if (token == null || token.accessToken() == null || token.accessToken().isBlank()) {
            throw providerError("카카오 Access Token을 발급받지 못했습니다.");
        }
        return token;
    }

    private ApiException providerError(String message) {
        return new ApiException(BAD_GATEWAY, "KAKAO_OAUTH_ERROR", message);
    }
}
