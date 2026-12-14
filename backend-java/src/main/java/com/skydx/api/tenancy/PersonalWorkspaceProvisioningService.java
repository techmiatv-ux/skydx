package com.skydx.api.tenancy;

import com.skydx.api.audit.AuditEntry;
import com.skydx.api.audit.AuditLogRepository;
import com.skydx.api.identity.UserAccount;
import com.skydx.api.identity.UserRepository;
import com.skydx.api.tenancy.ProvisioningOutcome.Kind;
import com.skydx.api.web.ApiException;
import com.skydx.api.web.ErrorCode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * P0-01A Personal Workspace Provisioning (spec section 9, with OD-03 option B: the
 * onboarding transaction creates the tenant and its subscription too).
 *
 * <p>Order of checks: user state and account type, then an Idempotency-Key replay, then an
 * existing tenant (whose subscription must be entitled), and only then creation. Denials and
 * failures are audited outside the provisioning transaction so they survive its rollback.
 */
@Service
public class PersonalWorkspaceProvisioningService {

    static final String OPERATION = "PROVISION_PERSONAL_WORKSPACE";
    static final String AUDIT_ACTION = "PERSONAL_WORKSPACE_PROVISION";
    static final String AUDIT_RESOURCE = "WORKSPACE";

    private static final Logger log = LoggerFactory.getLogger(PersonalWorkspaceProvisioningService.class);

    private final UserRepository users;
    private final TenantRepository tenants;
    private final SubscriptionRepository subscriptions;
    private final WorkspaceRepository workspaces;
    private final IdempotencyKeyRepository idempotencyKeys;
    private final PersonalWorkspaceViews views;
    private final PersonalWorkspaceWriter writer;
    private final ProvisioningEligibilityPolicy policy;
    private final AuditLogRepository audit;
    private final Clock clock;

    public PersonalWorkspaceProvisioningService(UserRepository users, TenantRepository tenants,
                                                SubscriptionRepository subscriptions, WorkspaceRepository workspaces,
                                                IdempotencyKeyRepository idempotencyKeys, PersonalWorkspaceViews views,
                                                PersonalWorkspaceWriter writer, ProvisioningEligibilityPolicy policy,
                                                AuditLogRepository audit, Clock clock) {
        this.users = users;
        this.tenants = tenants;
        this.subscriptions = subscriptions;
        this.workspaces = workspaces;
        this.idempotencyKeys = idempotencyKeys;
        this.views = views;
        this.writer = writer;
        this.policy = policy;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Provisions the caller's Individual Tenant and Personal Workspace, or returns the ones
     * that already exist.
     *
     * @param userId taken from the verified access token, never from the request (FR-02)
     */
    public ProvisioningOutcome provision(UUID userId, UUID idempotencyKey, String correlationId) {
        UserAccount user = users.findById(userId)
                // A correctly signed token for a user that does not exist: not authenticated.
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
        try {
            policy.checkUser(user);
        } catch (ApiException denied) {
            throw audited(denied, user.id(), null, null, correlationId);
        }

        Optional<ProvisioningOutcome> replay = replay(user.id(), idempotencyKey);
        if (replay.isPresent()) {
            return replay.get();
        }

        Optional<TenantRepository.Tenant> tenant = tenants.findOpenIndividualTenant(user.id());
        if (tenant.isPresent()) {
            return existing(user, tenant.get(), correlationId);
        }

        try {
            return new ProvisioningOutcome(Kind.CREATED, writer.createAll(user, idempotencyKey, correlationId, now()));
        } catch (DuplicateKeyException raceLost) {
            // A concurrent request for the same user committed first (AT-09). The unique index
            // rejected this one and its transaction rolled back; answer with what was committed.
            log.info("Concurrent provisioning for user {} resolved to the committed workspace", user.id());
            Optional<ProvisioningOutcome> replayed = replay(user.id(), idempotencyKey);
            if (replayed.isPresent()) {
                return replayed.get();
            }
            TenantRepository.Tenant committed = tenants.findOpenIndividualTenant(user.id())
                    .orElseThrow(() -> audited(new ApiException(ErrorCode.PROVISIONING_CONFLICT),
                            user.id(), null, null, correlationId));
            return existing(user, committed, correlationId);
        } catch (RuntimeException failure) {
            // Nothing was committed (AT-10); record the failure on its own.
            appendQuietly(new AuditEntry(user.id(), null, null, AUDIT_ACTION, AUDIT_RESOURCE, null,
                    AuditEntry.Outcome.FAILURE, ErrorCode.INTERNAL_ERROR.name(), correlationId));
            throw failure;
        }
    }

    /**
     * The user already has an Individual Tenant. As in section 9, entitlement is checked
     * before the existing workspace is returned (BR-10, AT-05, AT-08).
     */
    private ProvisioningOutcome existing(UserAccount user, TenantRepository.Tenant tenant, String correlationId) {
        if (!policy.isEntitled(subscriptions.findActive(tenant.id()).orElse(null), now().toInstant())) {
            throw audited(new ApiException(ErrorCode.SUBSCRIPTION_NOT_ACTIVE), user.id(), tenant.id(), null, correlationId);
        }
        if (!"ACTIVE".equals(tenant.status())) {
            throw audited(new ApiException(ErrorCode.PROVISIONING_CONFLICT, "The tenant is not active."),
                    user.id(), tenant.id(), null, correlationId);
        }
        WorkspaceRepository.Workspace workspace = workspaces.findPersonal(tenant.id())
                .filter(found -> "ACTIVE".equals(found.status()))
                .orElseThrow(() -> audited(
                        new ApiException(ErrorCode.PROVISIONING_CONFLICT, "The personal workspace is not active."),
                        user.id(), tenant.id(), null, correlationId));
        PersonalWorkspaceView view = views.findOwnerView(workspace.id(), user.id())
                .orElseThrow(() -> audited(
                        new ApiException(ErrorCode.PROVISIONING_CONFLICT, "The caller is not the workspace's active owner."),
                        user.id(), tenant.id(), workspace.id(), correlationId));
        return new ProvisioningOutcome(Kind.EXISTING, view);
    }

    /** BR-09: the same key from the same user, while unexpired, gets the first answer again. */
    private Optional<ProvisioningOutcome> replay(UUID userId, UUID idempotencyKey) {
        return idempotencyKeys.findWorkspaceId(userId, idempotencyKey, OPERATION, now())
                .flatMap(workspaceId -> views.findOwnerView(workspaceId, userId))
                .map(view -> new ProvisioningOutcome(Kind.REPLAYED, view));
    }

    private ApiException audited(ApiException denied, UUID userId, UUID tenantId, UUID workspaceId,
                                 String correlationId) {
        appendQuietly(new AuditEntry(userId, tenantId, workspaceId, AUDIT_ACTION, AUDIT_RESOURCE, workspaceId,
                AuditEntry.Outcome.DENIED, denied.code().name(), correlationId));
        return denied;
    }

    /** A failed audit write must not hide the original outcome; it is logged instead. */
    private void appendQuietly(AuditEntry entry) {
        try {
            audit.append(entry);
        } catch (RuntimeException e) {
            log.error("Could not write {} audit entry ({}) for user {}", entry.outcome(), entry.reasonCode(),
                    entry.actorUserId(), e);
        }
    }

    private OffsetDateTime now() {
        // PostgreSQL keeps microseconds; truncating keeps stored and returned values equal.
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
