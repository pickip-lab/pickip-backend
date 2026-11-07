package com.pickip.platform.oauth.slack;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
record SlackOAuthResponse(boolean ok, @JsonProperty("access_token") String accessToken,
                          @JsonProperty("token_type") String tokenType,
                          @JsonProperty("is_enterprise_install") boolean enterpriseInstall,
                          Team team, @JsonProperty("authed_user") AuthedUser authedUser) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Team(String id, String name) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record AuthedUser(String id) {}
}
