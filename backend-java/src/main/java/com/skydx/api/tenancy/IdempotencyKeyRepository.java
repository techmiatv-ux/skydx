package com.skydx.api.tenancy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Idempotency-Key records, scoped per user so one user's key never matches another's. */
@Repository
public class IdempotencyKeyRepository {

    private final JdbcClient jdbc;

    public IdempotencyKeyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The workspace an unexpired key produced for this user and operation. */
    public Optional<UUID> findWorkspaceId(UUID userId, UUID key, String operation, OffsetDateTime now) {
        return jdbc.sql("""
                        SELECT workspace_id FROM idempotency_keys
                        WHERE user_id = :userId AND idempotency_key = :key AND operation = :operation
                          AND expires_at > :now
                        """)
                .param("userId", userId)
                .param("key", key)
                .param("operation", operation)
                .param("now", now)
                .query((rs, row) -> rs.getObject(1, UUID.class))
                .optional();
    }

    public void insert(UUID userId, UUID key, String operation, UUID workspaceId, OffsetDateTime now,
                       OffsetDateTime expiresAt) {
        jdbc.sql("""
                        INSERT INTO idempotency_keys (user_id, idempotency_key, operation, workspace_id, created_at, expires_at)
                        VALUES (:userId, :key, :operation, :workspaceId, :now, :expiresAt)
                        """)
                .param("userId", userId)
                .param("key", key)
                .param("operation", operation)
                .param("workspaceId", workspaceId)
                .param("now", now)
                .param("expiresAt", expiresAt)
                .update();
    }
}
