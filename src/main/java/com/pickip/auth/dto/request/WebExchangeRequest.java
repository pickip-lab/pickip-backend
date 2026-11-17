package com.pickip.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WebExchangeRequest(
        @NotBlank String code,
        @NotBlank @Size(min = 43, max = 128) String codeVerifier
) {
}
