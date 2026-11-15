package com.pickip.platform.oauth.mattermost;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
record MattermostUserResponse(String id, String username, @JsonProperty("is_bot") boolean bot,
                              @JsonProperty("delete_at") long deletedAt) {}
