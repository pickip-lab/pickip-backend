package com.pickip.capture.source;

import java.time.Duration;

public class CaptureSourceException extends RuntimeException {
    private final boolean retryable;
    private final boolean connectionFailure;
    private final String errorCode;
    private final Duration retryAfter;

    public CaptureSourceException(String errorCode, boolean retryable) {
        this(errorCode, retryable, false);
    }

    public CaptureSourceException(String errorCode, boolean retryable, boolean connectionFailure) {
        this(errorCode, retryable, connectionFailure, Duration.ZERO);
    }

    public CaptureSourceException(String errorCode, boolean retryable, boolean connectionFailure,
                                  Duration retryAfter) {
        super("메시지 조회 실패: " + errorCode);
        this.retryable = retryable;
        this.connectionFailure = connectionFailure;
        this.errorCode = errorCode;
        this.retryAfter = retryAfter;
    }

    public boolean isRetryable() { return retryable; }
    public boolean isConnectionFailure() { return connectionFailure; }
    public String getErrorCode() { return errorCode; }
    public Duration getRetryAfter() { return retryAfter; }
}
