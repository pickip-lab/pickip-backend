package com.pickip.platform.oauth.mattermost;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
record MattermostOAuthResponse(@JsonProperty("access_token") String accessToken,
                               @JsonProperty("token_type") String tokenType) {}
