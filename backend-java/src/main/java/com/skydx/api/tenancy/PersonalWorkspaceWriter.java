package com.skydx.api.tenancy;

import com.skydx.api.audit.AuditEntry;
import com.skydx.api.audit.AuditLogRepository;
import com.skydx.api.identity.UserAccount;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The onboarding transaction (OD-03 option B; BR-06, FR-06, NFR-01). */
@Component
public class PersonalWorkspaceWriter {

    static final String WORKSPACE_NAME_SUFFIX = " Personal";
    static final int NAME_MAX_LENGTH = 200;

    private final TenantRepository tenants;
    private final SubscriptionRepository subscriptions;
    private final WorkspaceRepository workspaces;
    private final MembershipRepository memberships;
    private final IdempotencyKeyRepository idempotencyKeys;
    private final PersonalWorkspaceViews views;
    private final AuditLogRepository audit;
    private final ProvisioningProperties properties;

    public PersonalWorkspaceWriter(TenantRepository tenants, SubscriptionRepository subscriptions,
                                   WorkspaceRepository workspaces, MembershipRepository memberships,
                                   IdempotencyKeyRepository idempotencyKeys, PersonalWorkspaceViews views,
                                   AuditLogRepository audit, ProvisioningProperties properties) {
        this.tenants = tenants;
        this.subscriptions = subscriptions;
        this.workspaces = workspaces;
        this.memberships = memberships;
        this.idempotencyKeys = idempotencyKeys;
        this.views = views;
        this.audit = audit;
        this.properties = properties;
    }

    /**
     * Creates the Individual Tenant, its subscription (ACTIVE, no end date), the Personal
     * Workspace, the owner membership, the Idempotency-Key record and the success audit entry.
     * They all commit together or none do. If the user already has an open Individual Tenant,
     * the first insert fails with a DuplicateKeyException and nothing is written.
     */
    @Transactional
    public PersonalWorkspaceView createAll(UserAccount user, UUID idempotencyKey, String correlationId,
                                           OffsetDateTime now) {
        UUID tenantId = tenants.insertActiveIndividualTenant(user.displayName(), user.id(), now);
        subscriptions.insertActive(tenantId, properties.defaultPlanCode(), now, null);
        UUID workspaceId = workspaces.insertActivePersonal(tenantId, defaultWorkspaceName(user.displayName()), now);
        memberships.insertActiveOwner(workspaceId, user.id(), now);
        idempotencyKeys.insert(user.id(), idempotencyKey, PersonalWorkspaceProvisioningService.OPERATION,
                workspaceId, now, now.plus(properties.idempotencyKeyTtl()));
        audit.append(new AuditEntry(user.id(), tenantId, workspaceId,
                PersonalWorkspaceProvisioningService.AUDIT_ACTION, PersonalWorkspaceProvisioningService.AUDIT_RESOURCE,
                workspaceId, AuditEntry.Outcome.SUCCESS, null, correlationId));
        return views.findOwnerView(workspaceId, user.id())
                .orElseThrow(() -> new IllegalStateException("Provisioned workspace is not readable: " + workspaceId));
    }

    /** OD-05: the user's display name followed by "Personal", within the column length. */
    static String defaultWorkspaceName(String displayName) {
        String base = displayName.strip();
        int max = NAME_MAX_LENGTH - WORKSPACE_NAME_SUFFIX.length();
        if (base.length() > max) {
            base = base.substring(0, max).strip();
        }
        return base + WORKSPACE_NAME_SUFFIX;
    }
}
