package com.mdggu.security;

import java.time.Duration;

/** 비밀번호 시도 제한에 걸렸다. 429 와 Retry-After 로 답한다 */
public class TooManyAttemptsException extends RuntimeException {
    private final Duration retryAfter;

    public TooManyAttemptsException(Duration retryAfter) {
        super("Too many attempts");
        this.retryAfter = retryAfter;
    }

    public long retryAfterSeconds() {
        return Math.max(1, retryAfter.toSeconds());
    }
}
