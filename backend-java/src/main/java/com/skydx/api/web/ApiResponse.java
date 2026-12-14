package com.skydx.api.web;

/** Success envelope: {@code {"data": ..., "meta": {"correlationId": ...}}} (P0-01A section 8.1). */
public record ApiResponse<T>(T data, Meta meta) {

    public record Meta(String correlationId) {
    }

    public static <T> ApiResponse<T> of(T data, String correlationId) {
        return new ApiResponse<>(data, new Meta(correlationId));
    }
}
