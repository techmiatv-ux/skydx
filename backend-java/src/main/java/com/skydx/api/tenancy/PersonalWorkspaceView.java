package com.skydx.api.tenancy;

import java.time.Instant;
import java.util.UUID;

/**
 * Response body of POST /api/v1/me/personal-workspace (FR-10, section 8.1). The subscription
 * fields are an addition to the spec's example: under OD-03 option B this call creates the
 * subscription, so the client needs to see it. {@code subscriptionEndsAt} null means no end date.
 */
public record PersonalWorkspaceView(
        UUID tenantId,
        String tenantType,
        String tenantStatus,
        UUID workspaceId,
        String workspaceType,
        String workspaceStatus,
        String workspaceName,
        UUID membershipId,
        String role,
        UUID subscriptionId,
        String planCode,
        String subscriptionStatus,
        Instant subscriptionEndsAt,
        String provisioningStatus,
        Instant createdAt) {
}
