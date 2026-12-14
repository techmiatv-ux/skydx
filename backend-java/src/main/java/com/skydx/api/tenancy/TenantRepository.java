package com.skydx.api.tenancy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TenantRepository {

    public record Tenant(UUID id, String status) {
    }

    private final JdbcClient jdbc;

    public TenantRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The user's Individual Tenant that is not CLOSED; the unique index allows at most one. */
    public Optional<Tenant> findOpenIndividualTenant(UUID userId) {
        return jdbc.sql("""
                        SELECT id, status FROM tenants
                        WHERE created_by_user_id = :userId AND tenant_type = 'INDIVIDUAL' AND status <> 'CLOSED'
                        """)
                .param("userId", userId)
                .query((rs, row) -> new Tenant(rs.getObject("id", UUID.class), rs.getString("status")))
                .optional();
    }

    /** Fails with a DuplicateKeyException if the user already has an open Individual Tenant. */
    public UUID insertActiveIndividualTenant(String displayName, UUID userId, OffsetDateTime now) {
        return jdbc.sql("""
                        INSERT INTO tenants (tenant_type, display_name, status, created_by_user_id, created_at, updated_at)
                        VALUES ('INDIVIDUAL', :displayName, 'ACTIVE', :userId, :now, :now)
                        RETURNING id
                        """)
                .param("displayName", displayName)
                .param("userId", userId)
                .param("now", now)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
    }
}
