package com.fhg.business.dto.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResult<T>(
        int code,
        String message,
        T data,
        OffsetDateTime timestamp
) {
    public static <T> ApiResult<T> success(T data) {
        return new ApiResult<>(0, "OK", data, OffsetDateTime.now(ZoneOffset.UTC));
    }

    public static <T> ApiResult<T> failure(int code, String message) {
        return new ApiResult<>(code, message, null, OffsetDateTime.now(ZoneOffset.UTC));
    }
}
