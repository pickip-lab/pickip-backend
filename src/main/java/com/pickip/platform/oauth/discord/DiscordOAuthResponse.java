package com.pickip.platform.oauth.discord;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
record DiscordOAuthResponse(@JsonProperty("access_token") String accessToken,
                            @JsonProperty("token_type") String tokenType,
                            String scope, Guild guild) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Guild(String id, String name) {}
}
