package com.pickip.auth.domain;

import com.pickip.common.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.util.Locale;

public enum SocialProvider {
    KAKAO,
    NAVER;

    public static SocialProvider fromPath(String value) {
        try {
            return valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_SOCIAL_PROVIDER", "지원하지 않는 소셜 로그인 제공자입니다.");
        }
    }
}
