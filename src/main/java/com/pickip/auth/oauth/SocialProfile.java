package com.pickip.auth.oauth;

public record SocialProfile(
        String providerUserId,
        String email,
        String displayName,
        String profileImageUrl
) {
}
