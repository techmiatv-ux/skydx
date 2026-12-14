package com.skydx.api.tenancy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class WorkspaceRepository {

    public record Workspace(UUID id, String status) {
    }

    private final JdbcClient jdbc;

    public WorkspaceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The tenant's Personal Workspace that is not ARCHIVED (at most one, by unique index). */
    public Optional<Workspace> findPersonal(UUID tenantId) {
        return jdbc.sql("""
                        SELECT id, status FROM workspaces
                        WHERE tenant_id = :tenantId AND workspace_type = 'PERSONAL' AND status <> 'ARCHIVED'
                        """)
                .param("tenantId", tenantId)
                .query((rs, row) -> new Workspace(rs.getObject("id", UUID.class), rs.getString("status")))
                .optional();
    }

    public UUID insertActivePersonal(UUID tenantId, String name, OffsetDateTime now) {
        return jdbc.sql("""
                        INSERT INTO workspaces (tenant_id, workspace_type, name, status, created_at, updated_at)
                        VALUES (:tenantId, 'PERSONAL', :name, 'ACTIVE', :now, :now)
                        RETURNING id
                        """)
                .param("tenantId", tenantId)
                .param("name", name)
                .param("now", now)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
    }
}
