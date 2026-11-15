package com.pickip.platform.oauth.discord;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
record DiscordGuildResponse(String id, String name) {}
