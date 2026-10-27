package com.pickip.auth.dto.response;

import com.pickip.auth.service.AuthenticatedUser;

public record UserResponse(
        Long id,
        String email,
        String displayName,
        String profileImageUrl
) {
    public static UserResponse from(AuthenticatedUser user) {
        return new UserResponse(user.id(), user.email(), user.displayName(), user.profileImageUrl());
    }
}
