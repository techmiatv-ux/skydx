package com.skydx.api.tenancy;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class MembershipRepository {

    private final JdbcClient jdbc;

    public MembershipRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** BR-05 / FR-07: the user who provisions a Personal Workspace becomes its owner. */
    public UUID insertActiveOwner(UUID workspaceId, UUID userId, OffsetDateTime now) {
        return jdbc.sql("""
                        INSERT INTO workspace_members (workspace_id, user_id, role_code, status, joined_at, created_at, updated_at)
                        VALUES (:workspaceId, :userId, 'WORKSPACE_OWNER', 'ACTIVE', :now, :now, :now)
                        RETURNING id
                        """)
                .param("workspaceId", workspaceId)
                .param("userId", userId)
                .param("now", now)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
    }
}
