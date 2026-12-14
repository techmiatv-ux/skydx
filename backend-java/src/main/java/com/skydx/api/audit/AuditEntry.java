package com.skydx.api.audit;

import java.util.UUID;

/**
 * One audit event (FR-08, RBAC-08): who did what to which resource, in which tenant and
 * workspace, with what outcome. Never holds tokens, passwords or secrets.
 */
public record AuditEntry(
        UUID actorUserId,
        UUID tenantId,
        UUID workspaceId,
        String action,
        String resourceType,
        UUID resourceId,
        Outcome outcome,
        String reasonCode,
        String correlationId) {

    public enum Outcome {
        SUCCESS, DENIED, FAILURE
    }
}
