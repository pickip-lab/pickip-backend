package com.pickip.capture.source;

public class CaptureSourceException extends RuntimeException {
    private final boolean retryable;
    private final boolean connectionFailure;
    private final String errorCode;

    public CaptureSourceException(String errorCode, boolean retryable) {
        this(errorCode, retryable, false);
    }

    public CaptureSourceException(String errorCode, boolean retryable, boolean connectionFailure) {
        super("메시지 조회 실패: " + errorCode);
        this.retryable = retryable;
        this.connectionFailure = connectionFailure;
        this.errorCode = errorCode;
    }

    public boolean isRetryable() { return retryable; }
    public boolean isConnectionFailure() { return connectionFailure; }
    public String getErrorCode() { return errorCode; }
}
