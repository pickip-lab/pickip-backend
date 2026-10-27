package com.pickip.auth.service;

import com.pickip.auth.domain.User;

public record AuthenticatedUser(
        Long id,
        String email,
        String displayName,
        String profileImageUrl
) {
    public static AuthenticatedUser from(User user) {
        return new AuthenticatedUser(user.getId(), user.getEmail(), user.getDisplayName(), user.getProfileImageUrl());
    }
}
