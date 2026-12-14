package com.skydx.api.audit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Appends to audit_logs, which the database keeps append-only (see V2 migration). */
@Repository
public class AuditLogRepository {

    private final JdbcClient jdbc;

    public AuditLogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Joins the caller's transaction when there is one, so a success record commits or rolls
     * back with the change it describes. Called outside a transaction, it commits on its own:
     * that is how denials and failures are recorded after a rollback.
     */
    public void append(AuditEntry entry) {
        jdbc.sql("""
                        INSERT INTO audit_logs (actor_user_id, tenant_id, workspace_id, action, resource_type,
                                                resource_id, outcome, reason_code, correlation_id)
                        VALUES (:actor, :tenant, :workspace, :action, :resourceType,
                                :resourceId, :outcome, :reasonCode, :correlationId)
                        """)
                .param("actor", entry.actorUserId())
                .param("tenant", entry.tenantId())
                .param("workspace", entry.workspaceId())
                .param("action", entry.action())
                .param("resourceType", entry.resourceType())
                .param("resourceId", entry.resourceId())
                .param("outcome", entry.outcome().name())
                .param("reasonCode", entry.reasonCode())
                .param("correlationId", entry.correlationId())
                .update();
    }
}
