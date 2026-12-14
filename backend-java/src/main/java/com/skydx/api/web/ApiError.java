package com.skydx.api.web;

/** Error envelope: {@code {"error": {"code", "message", "correlationId"}}} (P0-01A section 8.2). */
public record ApiError(Body error) {

    public record Body(String code, String message, String correlationId) {
    }

    public static ApiError of(ErrorCode code, String message, String correlationId) {
        return new ApiError(new Body(code.name(), message, correlationId));
    }
}
