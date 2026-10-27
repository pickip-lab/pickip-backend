package com.pickip.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ExchangeTokenRequest(
        @NotBlank String code,
        @NotBlank @Size(min = 43, max = 128) String codeVerifier,
        @Size(max = 255) String deviceId
) {
}
