package com.skydx.api.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps failures of the /api/v1 controllers to the error envelope. Scoped to the new
 * packages so the legacy /api/properties endpoints keep their current responses.
 */
@RestControllerAdvice(basePackages = "com.skydx.api.tenancy")
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> handleApiException(ApiException ex, HttpServletRequest request) {
        return respond(ex.code(), ex.getMessage(), request);
    }

    /** Anything unexpected is a 500 with no internals in the body; the details go to the log. */
    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ApiError> handleUnexpected(RuntimeException ex, HttpServletRequest request) {
        log.error("Unexpected error handling {} {}", request.getMethod(), request.getRequestURI(), ex);
        return respond(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.defaultMessage(), request);
    }

    private static ResponseEntity<ApiError> respond(ErrorCode code, String message, HttpServletRequest request) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(code.status()).contentType(MediaType.APPLICATION_JSON);
        if (code == ErrorCode.UNAUTHENTICATED) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return response.body(ApiError.of(code, message, CorrelationIdFilter.of(request)));
    }
}
