package com.skydx.api.tenancy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads the response view of a Personal Workspace as seen by its owner. */
@Repository
public class PersonalWorkspaceViews {

    private final JdbcClient jdbc;

    public PersonalWorkspaceViews(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Empty unless the user is the workspace's ACTIVE owner. */
    public Optional<PersonalWorkspaceView> findOwnerView(UUID workspaceId, UUID userId) {
        return jdbc.sql("""
                        SELECT t.id AS tenant_id, t.tenant_type, t.status AS tenant_status,
                               w.id AS workspace_id, w.workspace_type, w.status AS workspace_status,
                               w.name AS workspace_name, w.created_at AS workspace_created_at,
                               m.id AS membership_id, m.role_code,
                               s.id AS subscription_id, s.plan_code, s.status AS subscription_status,
                               s.ends_at AS subscription_ends_at
                        FROM workspaces w
                        JOIN tenants t ON t.id = w.tenant_id
                        JOIN workspace_members m ON m.workspace_id = w.id AND m.user_id = :userId
                                                AND m.status = 'ACTIVE' AND m.role_code = 'WORKSPACE_OWNER'
                        LEFT JOIN subscriptions s ON s.tenant_id = t.id AND s.status = 'ACTIVE'
                        WHERE w.id = :workspaceId
                        """)
                .param("workspaceId", workspaceId)
                .param("userId", userId)
                .query((rs, row) -> {
                    OffsetDateTime endsAt = rs.getObject("subscription_ends_at", OffsetDateTime.class);
                    return new PersonalWorkspaceView(
                            rs.getObject("tenant_id", UUID.class),
                            rs.getString("tenant_type"),
                            rs.getString("tenant_status"),
                            rs.getObject("workspace_id", UUID.class),
                            rs.getString("workspace_type"),
                            rs.getString("workspace_status"),
                            rs.getString("workspace_name"),
                            rs.getObject("membership_id", UUID.class),
                            rs.getString("role_code"),
                            rs.getObject("subscription_id", UUID.class),
                            rs.getString("plan_code"),
                            rs.getString("subscription_status"),
                            endsAt == null ? null : endsAt.toInstant(),
                            "COMPLETED",
                            rs.getObject("workspace_created_at", OffsetDateTime.class).toInstant());
                })
                .optional();
    }
}
