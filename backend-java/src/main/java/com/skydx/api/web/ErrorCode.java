package com.skydx.api.web;

/** Error codes of the API error contract (P0-01A section 8.2), with their HTTP status. */
public enum ErrorCode {
    UNAUTHENTICATED(401, "Authentication is required."),
    ACCESS_DENIED(403, "You are not allowed to perform this action."),
    IDEMPOTENCY_KEY_REQUIRED(400, "The Idempotency-Key header is required."),
    IDEMPOTENCY_KEY_INVALID(400, "The Idempotency-Key header must be a UUID."),
    ACCOUNT_TYPE_NOT_ALLOWED(403, "Only individual accounts can have a personal workspace."),
    SUBSCRIPTION_NOT_ACTIVE(403, "An active subscription is required."),
    USER_NOT_ACTIVE(422, "The user account is not active."),
    PROVISIONING_CONFLICT(409, "The personal workspace cannot be provisioned in its current state."),
    INTERNAL_ERROR(500, "An unexpected error occurred.");

    private final int status;
    private final String defaultMessage;

    ErrorCode(int status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public int status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
