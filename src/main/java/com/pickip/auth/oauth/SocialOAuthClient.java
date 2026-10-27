package com.pickip.auth.oauth;

import com.pickip.auth.domain.SocialProvider;

import java.net.URI;

public interface SocialOAuthClient {
    SocialProvider provider();

    URI buildAuthorizationUri(String state);

    SocialProfile fetchProfile(String authorizationCode);
}
