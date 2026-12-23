package com.pickip.platform.oauth.discord;

import java.util.List;

public record DiscordMemberGrant(String userId, List<String> guildIds) {}
