package com.pickip.auth.service;

import com.pickip.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Component
public class TokenCryptoService {

    private static final Pattern PKCE_VALUE = Pattern.compile("^[A-Za-z0-9._~-]{43,128}$");
    private final SecureRandom secureRandom = new SecureRandom();

    public String randomToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String hash(String value) {
        return HexFormat.of().formatHex(sha256(value));
    }

    public void validateCodeChallenge(String codeChallenge) {
        if (codeChallenge == null || !PKCE_VALUE.matcher(codeChallenge).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CODE_CHALLENGE", "PKCE code challenge 형식이 올바르지 않습니다.");
        }
    }

    public boolean matchesPkce(String verifier, String expectedChallenge) {
        if (verifier == null || !PKCE_VALUE.matcher(verifier).matches()) {
            return false;
        }
        String actualChallenge = Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(verifier));
        return MessageDigest.isEqual(
                actualChallenge.getBytes(StandardCharsets.US_ASCII),
                expectedChallenge.getBytes(StandardCharsets.US_ASCII)
        );
    }

    private byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 알고리즘을 사용할 수 없습니다.", exception);
        }
    }
}
