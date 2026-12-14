# P0-01A Personal Workspace Provisioning: implementation notes

Spec: SKY-P0-01A-SPEC v0.1 (`spec/SkyDX_P0-01A_Feature_Spec_Personal_Workspace_Provisioning_v0.1_VI.docx`).
API contract as built: [api-contract.yaml](api-contract.yaml).

The spec is still a v0.1 draft and its approval table (section 16) is empty. The decisions below were taken
during implementation on 2026-12-14 and need to be recorded there before this branch is merged.

## What was built

- `POST /api/v1/me/personal-workspace` (Spring Boot 4.2). One transaction creates the user's Individual
  Tenant, its subscription, the Personal Workspace and the caller's `WORKSPACE_OWNER` membership.
- Migration `V2__create_tenancy_foundation.sql`: `users`, `tenants`, `subscriptions`, `workspaces`,
  `workspace_members`, `audit_logs` (append-only) and `idempotency_keys`.
- Bearer-token security, deny by default, with a JSON error envelope and correlation IDs.
- Tests for AT-01 to AT-13, run over HTTP against the whole application and a real PostgreSQL.
- An onboarding screen at `#/onboarding`, and CI for the backend and frontend.

## Decisions

| Item | Decision | Notes | To confirm |
|---|---|---|---|
| OD-01 | One open Individual Tenant per user, enforced by unique index `uq_open_individual_tenant_per_user`. | Section 7.1 says not to add a per-user index before OD-01 is approved. This index is what makes AT-09 safe: each request creates its own tenant, so a per-tenant index cannot catch the race. If OD-01 changes, the concurrency design must change too. | PO |
| OD-02 | One Personal Workspace per tenant. A SUSPENDED workspace still counts; only ARCHIVED ones do not. | Section 7.1's sketch counted ACTIVE workspaces only, which would let a user get around a suspension by provisioning again. | PO |
| OD-03 | Option B: one onboarding transaction creates the tenant, subscription, workspace, membership, the Idempotency-Key record and the success audit row. | | PO, Tech Lead |
| New subscription | ACTIVE, plan `INDIVIDUAL_PILOT`, starting now, no end date, until billing exists. | Plan set by `skydx.provisioning.default-plan-code`. | PO |
| OD-04 | An existing tenant without an entitled subscription gets 403 `SUBSCRIPTION_NOT_ACTIVE`. There is no separate `SUBSCRIPTION_REQUIRED`. | Under option B this happens only when a subscription lapses after provisioning, or for data created outside this flow. | PO |
| OD-05 | Default name: the display name followed by " Personal", shortened to fit 200 characters. | | PO |
| OD-06 | Nothing is deleted. A user whose subscription lapsed gets 403 and keeps their data. | | PO |
| OD-07 | Idempotency-Key records are valid for 24 hours (`skydx.provisioning.idempotency-key-ttl`). | Expired rows are ignored but not deleted yet; see follow-ups. | Tech Lead |
| AT-04 | A SUSPENDED or CLOSED user gets 422 `USER_NOT_ACTIVE`, per the contract table in section 8. Status is checked before account type. | | QA |
| AT-06, AT-11 | User, tenant and workspace IDs in the body or query string are ignored, not rejected. The call provisions the caller's own workspace (201 or 200). | AT-06 expects 403, but the endpoint reads nothing from the request apart from the token and two headers, so there is nothing for a client to "use". | QA |
| Users | A minimal `users` table (display name, `account_type`, status) is created here. EPIC-200 adds credentials and contact details. | FR-03 needs `account_type` on the user. | Tech Lead |
| Authentication | Until EPIC-200: HS256 JWTs signed with `SKYDX_JWT_SECRET`, which must be at least 32 bytes or startup fails. `sub` must be the user's UUID and `exp` is required; `nbf` is honoured, and `iss` is checked when `SKYDX_JWT_ISSUER` is set. Other algorithms are rejected. A valid token for an unknown user gets 401. | When login moves to a separate auth server, switch to asymmetric keys (JWKS). | Tech Lead |
| Deny by default | `/api/v1/**` needs a token. `/api/health` and the prototype `/api/properties/**` stay open for now and are marked LEGACY in `SecurityConfig`. Every other path gets 401 without a token and 403 with one. | Spring Security 7 always serves the public RFC 9728 document `/.well-known/oauth-protected-resource`. Its default claim of certificate-bound tokens is corrected to false. | Tech Lead |
| Audit | `audit_logs` is created here; P0-05 owns it from now on. Database triggers reject UPDATE, DELETE and TRUNCATE. A success row is written inside the provisioning transaction; DENIED and FAILURE rows are written after the rollback, so they survive it. | Replays and 200 answers only read data and are not audited. | Tech Lead, QA |
| Response | The fields of section 8.1, plus `workspaceName`, `subscriptionId`, `planCode`, `subscriptionStatus` and `subscriptionEndsAt` (null means no end date), because under option B the call creates the subscription. | A replay returns 201 with `Idempotent-Replayed: true` and the current state of the resources the first call created, not a stored copy of the first response. | Tech Lead |
| 409 | `PROVISIONING_CONFLICT` when the tenant is not ACTIVE, the Personal Workspace is not ACTIVE (for example SUSPENDED), or the caller is not its active owner. | A request that loses the race to a concurrent one gets 200 with the winner's workspace (section 9, step 8). | QA |
| Platform | Spring Boot 4.2 (Spring Security 7.2, Jackson 3), which the repository already used, not the spec's "Spring Boot 3". | Open-source support for Spring Boot 3.5 ended in June 2026. | Tech Lead |

## Processing order

1. Spring Security validates the token (401).
2. The `Idempotency-Key` header must be present and a canonical UUID (400).
3. The user is loaded (401 if unknown), then checked for status (422) and account type (403). Denials are audited.
4. If the same key was used by the same user within 24 hours, the first answer is replayed (201).
5. If the user already has an open Individual Tenant, the request is checked for entitlement (403), then for an
   ACTIVE tenant, an ACTIVE workspace and an active owner (409). If all pass, the existing workspace is returned (200).
6. Otherwise the onboarding transaction runs (201).
   - If a unique index rejects it, the user's committed workspace is reloaded and returned (200, or a replay).
   - Any other failure rolls everything back, writes a FAILURE audit row and returns 500.

## Running it locally

1. Create `.env` in the repository root. It is git-ignored.

   ```
   DB_PASSWORD=<choose a password>
   SKYDX_JWT_SECRET=<output of: openssl rand -base64 48>
   ```

2. Start the stack with `docker compose up -d --build`. Compose refuses to start without `SKYDX_JWT_SECRET`.
3. Get a token with `TOKEN=$(scripts/dev-token.sh "Lan Nguyen")`.
   - Optional second and third arguments set the account type (`INDIVIDUAL` or `BUSINESS`) and the status
     (`ACTIVE`, `SUSPENDED` or `CLOSED`).
   - The same display name always maps to the same user.
4. Call the API, using any new UUID as the key:

   ```
   curl -i -X POST http://localhost:8080/api/v1/me/personal-workspace \
     -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: <new UUID>"
   ```

5. To use the screen, open http://localhost:3000/#/onboarding and paste the token into the development-only box.
   Production builds contain no token box; that screen will get its token from login (EPIC-200).

## Tests

`mvn verify` in `backend-java` runs every test. The integration tests need Docker, because Testcontainers
starts `postgres:17`. Without a local JDK, run Maven in Docker:

```
docker run --rm -v "<repo>/backend-java:/app" -v skydx-m2:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -w /app maven:3.9-eclipse-temurin-21 mvn -B verify
```

CI (`.github/workflows/ci.yml`) runs `mvn verify`, plus the frontend lint and build, on every pull request and
every push to `main`.

All tests for the acceptance criteria are in `PersonalWorkspaceProvisioningTests`:

| AT | Test | What it checks |
|---|---|---|
| AT-01 | `at01_provisionsPersonalWorkspace` | 201, every response field, one row in each table, a 24-hour key |
| AT-02 | `at02_rejectsMissingOrInvalidToken` (10 cases) | A missing token, not a JWT, wrong secret, HS384, `alg: none`, expired, no `exp`, not yet valid, a non-UUID subject, an unknown user: each gets 401 and writes nothing |
| AT-03 | `at03_refusesBusinessAccount` | 403 `ACCOUNT_TYPE_NOT_ALLOWED` and a DENIED audit row |
| AT-04 | `at04_refusesInactiveUser` (3 cases) | 422 `USER_NOT_ACTIVE`, checked before account type |
| AT-05 | `at05_refusesWithoutEntitledSubscription` (6 cases) | PENDING, EXPIRED, CANCELLED, ACTIVE but ended, not yet started, and no subscription: each gets 403 and creates nothing |
| AT-06, AT-11 | `at06_at11_ignoresIdsFromTheRequest` | IDs in the body and query are ignored; the other user's tenant and workspace are untouched |
| AT-07 | `at07_replaysSameIdempotencyKey` | 201 with `Idempotent-Replayed`, the same body, one row in each table |
| AT-08 | `at08_returnsExistingWorkspaceForNewKey` | 200 with the same workspace |
| AT-09 | `at09_concurrentRequestsCreateOneWorkspace` | Two requests held together past the existence check: one 201 and one 200, one row in each table |
| AT-10 | `at10_rollsBackOnFailure` | A failing membership insert gives 500, leaves no rows and writes a FAILURE audit row; a retry with the same key gets 201 |
| AT-12 | `at12_auditsSuccessWithCorrelationId`, `at12_replacesInvalidCorrelationId` | Every audit field; the caller's correlation ID is used if it is a UUID and replaced otherwise |
| AT-13 | `at13_logsContainNoTokensOrSecrets` | With security, web and application logging at TRACE, the output contains no token, signature or secret, and error lines carry the correlation ID |
| AT-14 | none | Deferred to P0-03, the first tenant-scoped read endpoint, as section 10 of the spec says |

The same class also covers:

- 400 for a missing or malformed Idempotency-Key.
- Idempotency-Keys scoped to each user.
- 409 for a suspended workspace or tenant.
- Deny by default, the RFC 9728 metadata, and the open LEGACY property list.
- The append-only `audit_logs` table.

Unit tests cover the eligibility policy, the workspace name, the UUID parser and the JWT secret check.

## Not done yet

- AT-14, together with P0-03.
- NFR-07 (p95 under 1 second on staging) is not measured, because there is no staging environment yet.
- A scheduled job to delete expired `idempotency_keys` rows.
- Login (EPIC-200), which replaces `scripts/dev-token.sh` and the development token box.
- After onboarding, the screen links to the property list. It should open the Personal Workspace once that
  screen exists.
- Closing the LEGACY endpoints when Property is rebuilt with tenancy. The `properties` table has no tenant
  column, so every visitor sees every listing.
