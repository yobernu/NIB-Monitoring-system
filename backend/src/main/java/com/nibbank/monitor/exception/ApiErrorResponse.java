package com.nibbank.monitor.exception;

import java.time.Instant;

/**
 * Uniform error body for every non-2xx API response.
 * {@code error} and {@code message} intentionally carry the same human-readable text so that
 * clients reading either field display something meaningful.
 */
public record ApiErrorResponse(String timestamp, int status, String code, String error, String message, String path) {

    public static ApiErrorResponse of(int status, String code, String message, String path) {
        return new ApiErrorResponse(Instant.now().toString(), status, code, message, message, path);
    }
}
