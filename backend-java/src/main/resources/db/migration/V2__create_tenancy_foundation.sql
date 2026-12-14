-- P0-01A Personal Workspace Provisioning: tenancy foundation.
-- Source: SkyDX P0-01A Feature Spec v0.1, section 7 (Data Model & ERD) and 7.1.
-- Decisions applied (see docs/features/P0-01A/implementation-notes.md):
--   OD-01/OD-02  one Individual Tenant and one Personal Workspace per user
--   OD-03        option B: one onboarding transaction creates tenant, subscription,
--                workspace and membership together
--   OD-07        Idempotency-Key records kept 24 hours

-- Minimal user identity. EPIC-200 (authentication) adds credentials and contact details.
CREATE TABLE users (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    display_name VARCHAR(200) NOT NULL,
    account_type VARCHAR(20)  NOT NULL CHECK (account_type IN ('INDIVIDUAL', 'BUSINESS')),
    status       VARCHAR(20)  NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE tenants (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_type        VARCHAR(20)  NOT NULL CHECK (tenant_type IN ('INDIVIDUAL', 'BUSINESS')),
    display_name       VARCHAR(200) NOT NULL,
    status             VARCHAR(20)  NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    created_by_user_id UUID         NOT NULL REFERENCES users (id),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- OD-01: at most one open Individual Tenant per user. Provisioning creates the tenant, so
-- this index is what stops two concurrent requests from each creating one (AT-09, NFR-05).
CREATE UNIQUE INDEX uq_open_individual_tenant_per_user
    ON tenants (created_by_user_id)
    WHERE tenant_type = 'INDIVIDUAL' AND status <> 'CLOSED';

CREATE TABLE subscriptions (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID        NOT NULL REFERENCES tenants (id),
    plan_code  VARCHAR(50) NOT NULL,
    status     VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'ACTIVE', 'EXPIRED', 'CANCELLED')),
    starts_at  TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ, -- NULL means no end date
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_subscription_window CHECK (ends_at IS NULL OR ends_at > starts_at)
);

-- Subscription history is kept, but a tenant has at most one ACTIVE subscription.
CREATE UNIQUE INDEX uq_active_subscription_per_tenant
    ON subscriptions (tenant_id)
    WHERE status = 'ACTIVE';
CREATE INDEX idx_subscriptions_tenant_status_window
    ON subscriptions (tenant_id, status, starts_at, ends_at);

CREATE TABLE workspaces (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      UUID         NOT NULL REFERENCES tenants (id),
    workspace_type VARCHAR(20)  NOT NULL CHECK (workspace_type IN ('PERSONAL', 'BUSINESS')),
    name           VARCHAR(200) NOT NULL,
    status         VARCHAR(20)  NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'ARCHIVED')),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- OD-02: one Personal Workspace per tenant. A SUSPENDED one still counts, so suspension
-- cannot be bypassed by provisioning again; only ARCHIVED workspaces are excluded.
CREATE UNIQUE INDEX uq_personal_workspace_per_tenant
    ON workspaces (tenant_id)
    WHERE workspace_type = 'PERSONAL' AND status <> 'ARCHIVED';
CREATE INDEX idx_workspaces_tenant ON workspaces (tenant_id);

CREATE TABLE workspace_members (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID        NOT NULL REFERENCES workspaces (id),
    user_id      UUID        NOT NULL REFERENCES users (id),
    -- P0-02 (canonical role and permission matrix) adds the other workspace roles.
    role_code    VARCHAR(40) NOT NULL CHECK (role_code IN ('WORKSPACE_OWNER')),
    status       VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'REMOVED')),
    joined_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_workspace_member UNIQUE (workspace_id, user_id)
);
CREATE INDEX idx_workspace_members_user ON workspace_members (user_id);

-- P0-05 audit trail, created here because P0-01A is its first writer.
-- No foreign keys on purpose: audit rows must outlive the rows they describe.
CREATE TABLE audit_logs (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_user_id  UUID,
    tenant_id      UUID,
    workspace_id   UUID,
    action         VARCHAR(100) NOT NULL,
    resource_type  VARCHAR(50)  NOT NULL,
    resource_id    UUID,
    outcome        VARCHAR(20)  NOT NULL CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE')),
    reason_code    VARCHAR(100),
    correlation_id VARCHAR(64)  NOT NULL
);
CREATE INDEX idx_audit_logs_tenant_time ON audit_logs (tenant_id, occurred_at);
CREATE INDEX idx_audit_logs_actor_time ON audit_logs (actor_user_id, occurred_at);
CREATE INDEX idx_audit_logs_correlation ON audit_logs (correlation_id);

-- Append-only: UPDATE, DELETE and TRUNCATE are rejected.
CREATE FUNCTION reject_audit_log_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_logs is append-only';
END;
$$;

CREATE TRIGGER audit_logs_append_only
    BEFORE UPDATE OR DELETE ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION reject_audit_log_change();
CREATE TRIGGER audit_logs_no_truncate
    BEFORE TRUNCATE ON audit_logs
    FOR EACH STATEMENT EXECUTE FUNCTION reject_audit_log_change();

-- Idempotency-Key records, scoped per user (OD-07: 24 hours; expired rows are ignored).
CREATE TABLE idempotency_keys (
    user_id         UUID         NOT NULL REFERENCES users (id),
    idempotency_key UUID         NOT NULL,
    operation       VARCHAR(100) NOT NULL,
    workspace_id    UUID         NOT NULL REFERENCES workspaces (id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (user_id, idempotency_key)
);
