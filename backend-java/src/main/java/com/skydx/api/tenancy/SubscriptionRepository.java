package com.skydx.api.tenancy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SubscriptionRepository {

    /** {@code endsAt} is null when the subscription has no end date. */
    public record Subscription(UUID id, String planCode, String status, OffsetDateTime startsAt, OffsetDateTime endsAt) {
    }

    private final JdbcClient jdbc;

    public SubscriptionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The tenant's ACTIVE subscription, if any (at most one, by unique index). */
    public Optional<Subscription> findActive(UUID tenantId) {
        return jdbc.sql("""
                        SELECT id, plan_code, status, starts_at, ends_at FROM subscriptions
                        WHERE tenant_id = :tenantId AND status = 'ACTIVE'
                        """)
                .param("tenantId", tenantId)
                .query((rs, row) -> new Subscription(
                        rs.getObject("id", UUID.class),
                        rs.getString("plan_code"),
                        rs.getString("status"),
                        rs.getObject("starts_at", OffsetDateTime.class),
                        rs.getObject("ends_at", OffsetDateTime.class)))
                .optional();
    }

    public UUID insertActive(UUID tenantId, String planCode, OffsetDateTime startsAt, OffsetDateTime endsAt) {
        return jdbc.sql("""
                        INSERT INTO subscriptions (tenant_id, plan_code, status, starts_at, ends_at, created_at, updated_at)
                        VALUES (:tenantId, :planCode, 'ACTIVE', :startsAt, :endsAt, :startsAt, :startsAt)
                        RETURNING id
                        """)
                .param("tenantId", tenantId)
                .param("planCode", planCode)
                .param("startsAt", startsAt)
                .param("endsAt", endsAt)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .single();
    }
}
