package com.skydx.api.support;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Inserts and counts rows for one test's own users. Every test creates fresh users, so tests
 * never need to clean up (audit_logs is append-only and could not be cleaned anyway).
 */
public class TestData {

    /** IDs of seeded rows; {@code subscriptionId} is null when no subscription was seeded. */
    public record Provisioned(UUID tenantId, UUID subscriptionId, UUID workspaceId, UUID membershipId) {
    }

    private final JdbcClient jdbc;

    public TestData(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A user whose display name is made unique with a random suffix. */
    public UUID user(String displayName, String accountType, String status) {
        return jdbc.sql("INSERT INTO users (display_name, account_type, status) VALUES (:name, :type, :status) RETURNING id")
                .param("name", displayName + " " + UUID.randomUUID().toString().substring(0, 8))
                .param("type", accountType)
                .param("status", status)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
    }

    public String displayName(UUID userId) {
        return jdbc.sql("SELECT display_name FROM users WHERE id = :id").param("id", userId).query(String.class).single();
    }

    /**
     * Rows as if the user had been provisioned earlier and things had changed since: an ACTIVE
     * Individual Tenant, a subscription in the given state (none if {@code subscriptionStatus} is
     * null), a Personal Workspace in the given state and an ACTIVE owner membership.
     */
    public Provisioned provisioned(UUID userId, String subscriptionStatus, OffsetDateTime startsAt,
                                   OffsetDateTime endsAt, String workspaceStatus) {
        UUID tenantId = jdbc.sql("""
                        INSERT INTO tenants (tenant_type, display_name, status, created_by_user_id)
                        VALUES ('INDIVIDUAL', 'Seeded tenant', 'ACTIVE', :user) RETURNING id
                        """)
                .param("user", userId)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
        UUID subscriptionId = subscriptionStatus == null ? null : jdbc.sql("""
                        INSERT INTO subscriptions (tenant_id, plan_code, status, starts_at, ends_at)
                        VALUES (:tenant, 'INDIVIDUAL_PILOT', :status, :startsAt, :endsAt) RETURNING id
                        """)
                .param("tenant", tenantId)
                .param("status", subscriptionStatus)
                .param("startsAt", startsAt)
                .param("endsAt", endsAt)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
        UUID workspaceId = jdbc.sql("""
                        INSERT INTO workspaces (tenant_id, workspace_type, name, status)
                        VALUES (:tenant, 'PERSONAL', 'Seeded workspace', :status) RETURNING id
                        """)
                .param("tenant", tenantId)
                .param("status", workspaceStatus)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
        UUID membershipId = jdbc.sql("""
                        INSERT INTO workspace_members (workspace_id, user_id, role_code, status)
                        VALUES (:workspace, :user, 'WORKSPACE_OWNER', 'ACTIVE') RETURNING id
                        """)
                .param("workspace", workspaceId)
                .param("user", userId)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
        return new Provisioned(tenantId, subscriptionId, workspaceId, membershipId);
    }

    public void setTenantStatus(UUID tenantId, String status) {
        jdbc.sql("UPDATE tenants SET status = :status WHERE id = :id").param("status", status).param("id", tenantId).update();
    }

    public long tenants(UUID userId) {
        return count("SELECT count(*) FROM tenants WHERE created_by_user_id = :user", userId);
    }

    public long subscriptions(UUID userId) {
        return count("""
                SELECT count(*) FROM subscriptions s JOIN tenants t ON t.id = s.tenant_id
                WHERE t.created_by_user_id = :user
                """, userId);
    }

    public long workspaces(UUID userId) {
        return count("""
                SELECT count(*) FROM workspaces w JOIN tenants t ON t.id = w.tenant_id
                WHERE t.created_by_user_id = :user
                """, userId);
    }

    public long memberships(UUID userId) {
        return count("SELECT count(*) FROM workspace_members WHERE user_id = :user", userId);
    }

    public long idempotencyKeys(UUID userId) {
        return count("SELECT count(*) FROM idempotency_keys WHERE user_id = :user", userId);
    }

    public boolean isMember(UUID workspaceId, UUID userId) {
        return jdbc.sql("SELECT count(*) FROM workspace_members WHERE workspace_id = :workspace AND user_id = :user")
                .param("workspace", workspaceId)
                .param("user", userId)
                .query(Long.class)
                .single() > 0;
    }

    public Map<String, Object> row(String table, UUID id) {
        // Table names come from the tests themselves, never from input.
        return jdbc.sql("SELECT * FROM " + table + " WHERE id = :id").param("id", id).query().singleRow();
    }

    public List<Map<String, Object>> auditRows(UUID userId) {
        return jdbc.sql("SELECT * FROM audit_logs WHERE actor_user_id = :user ORDER BY id")
                .param("user", userId)
                .query()
                .listOfRows();
    }

    private long count(String sql, UUID userId) {
        return jdbc.sql(sql).param("user", userId).query(Long.class).single();
    }
}
