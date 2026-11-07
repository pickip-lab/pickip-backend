package com.pickip.capture.source;

public class CaptureSourceException extends RuntimeException {
    private final boolean retryable;
    private final String errorCode;

    public CaptureSourceException(String errorCode, boolean retryable) {
        super("메시지 조회 실패: " + errorCode);
        this.retryable = retryable;
        this.errorCode = errorCode;
    }

    public boolean isRetryable() { return retryable; }
    public String getErrorCode() { return errorCode; }
}
