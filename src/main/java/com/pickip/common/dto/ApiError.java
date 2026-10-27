package com.pickip.common.dto;

import java.time.Instant;

public record ApiError(String code, String message, Instant timestamp) {
}
