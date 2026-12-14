package com.skydx.api.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.skydx.api.support.PostgresContainerConfig;
import com.skydx.api.support.TestData;
import com.skydx.api.support.TestTokens;
import com.skydx.api.web.Uuids;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

/**
 * Acceptance tests AT-01 to AT-13 of the P0-01A feature spec (section 11), run over HTTP
 * against the whole application and a real PostgreSQL. AT-14 (cross-tenant access through
 * other APIs) waits for P0-03, which adds the first tenant-scoped resource API.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "skydx.security.jwt.secret=" + TestTokens.SECRET,
        // Not used by these tests; the clients only need well-formed URLs to start.
        "spring.data.redis.url=redis://localhost:6379",
        "elasticsearch.url=http://localhost:9200"})
@Import(PostgresContainerConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class PersonalWorkspaceProvisioningTests {

    private static final String ENDPOINT = "/api/v1/me/personal-workspace";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private LoggingSystem loggingSystem;

    @MockitoSpyBean
    private TenantRepository tenants;

    @MockitoSpyBean
    private MembershipRepository memberships;

    private TestData data;

    @BeforeEach
    void setUp() {
        data = new TestData(jdbc);
    }

    @Test
    @DisplayName("AT-01: an active individual user gets a tenant, subscription, workspace and owner membership")
    void at01_provisionsPersonalWorkspace() {
        UUID userId = data.user("Lan Nguyen", "INDIVIDUAL", "ACTIVE");
        UUID key = UUID.randomUUID();

        Response response = provision(TestTokens.forUser(userId), key);

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.header("Idempotent-Replayed")).isNull();
        JsonNode body = response.data();
        assertThat(body.path("tenantType").asString()).isEqualTo("INDIVIDUAL");
        assertThat(body.path("tenantStatus").asString()).isEqualTo("ACTIVE");
        assertThat(body.path("workspaceType").asString()).isEqualTo("PERSONAL");
        assertThat(body.path("workspaceStatus").asString()).isEqualTo("ACTIVE");
        assertThat(body.path("workspaceName").asString()).isEqualTo(data.displayName(userId) + " Personal");
        assertThat(body.path("role").asString()).isEqualTo("WORKSPACE_OWNER");
        assertThat(body.path("planCode").asString()).isEqualTo("INDIVIDUAL_PILOT");
        assertThat(body.path("subscriptionStatus").asString()).isEqualTo("ACTIVE");
        assertThat(body.path("subscriptionEndsAt").isNull()).isTrue();
        assertThat(body.path("provisioningStatus").asString()).isEqualTo("COMPLETED");
        assertThat(Instant.parse(body.path("createdAt").asString())).isBefore(Instant.now().plusSeconds(1));
        assertThat(response.body().path("meta").path("correlationId").asString())
                .isEqualTo(response.header("X-Correlation-Id"));

        UUID tenantId = response.id("tenantId");
        UUID workspaceId = response.id("workspaceId");
        assertThat(data.row("tenants", tenantId))
                .containsEntry("tenant_type", "INDIVIDUAL")
                .containsEntry("status", "ACTIVE")
                .containsEntry("created_by_user_id", userId);
        Map<String, Object> subscription = data.row("subscriptions", response.id("subscriptionId"));
        assertThat(subscription)
                .containsEntry("tenant_id", tenantId)
                .containsEntry("plan_code", "INDIVIDUAL_PILOT")
                .containsEntry("status", "ACTIVE");
        assertThat(subscription.get("ends_at")).isNull();
        assertThat(data.row("workspaces", workspaceId))
                .containsEntry("tenant_id", tenantId)
                .containsEntry("workspace_type", "PERSONAL")
                .containsEntry("status", "ACTIVE");
        assertThat(data.row("workspace_members", response.id("membershipId")))
                .containsEntry("workspace_id", workspaceId)
                .containsEntry("user_id", userId)
                .containsEntry("role_code", "WORKSPACE_OWNER")
                .containsEntry("status", "ACTIVE");
        assertProvisionedOnce(userId);
        assertThat(jdbc.sql("""
                        SELECT CAST(extract(epoch FROM expires_at - created_at) AS bigint) FROM idempotency_keys
                        WHERE user_id = :user AND idempotency_key = :key
                        """)
                .param("user", userId)
                .param("key", key)
                .query(Long.class)
                .single())
                .as("OD-07: Idempotency-Key kept 24 hours")
                .isEqualTo(Duration.ofHours(24).toSeconds());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(BadToken.class)
    @DisplayName("AT-02: no usable token means 401 and nothing written")
    void at02_rejectsMissingOrInvalidToken(BadToken badToken) {
        UUID userId = data.user("Quang Le", "INDIVIDUAL", "ACTIVE");

        Response response = provision(badToken.forUser(userId), UUID.randomUUID());

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.errorCode()).isEqualTo("UNAUTHENTICATED");
        assertThat(response.header("WWW-Authenticate")).startsWith("Bearer");
        assertThat(response.body().path("error").path("correlationId").asString())
                .isEqualTo(response.header("X-Correlation-Id"));
        assertNothingProvisioned(userId);
        assertThat(data.auditRows(userId)).isEmpty();
    }

    @Test
    @DisplayName("AT-03: a business account is refused with 403")
    void at03_refusesBusinessAccount() {
        UUID userId = data.user("Acme Realty", "BUSINESS", "ACTIVE");

        Response response = provision(TestTokens.forUser(userId), UUID.randomUUID());

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.errorCode()).isEqualTo("ACCOUNT_TYPE_NOT_ALLOWED");
        assertNothingProvisioned(userId);
        assertDeniedAudit(userId, "ACCOUNT_TYPE_NOT_ALLOWED", response);
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"INDIVIDUAL, SUSPENDED", "INDIVIDUAL, CLOSED", "BUSINESS, SUSPENDED"})
    @DisplayName("AT-04: a user who is not active is refused with 422, before the account type is checked")
    void at04_refusesInactiveUser(String accountType, String status) {
        UUID userId = data.user("Hoa Pham", accountType, status);

        Response response = provision(TestTokens.forUser(userId), UUID.randomUUID());

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.errorCode()).isEqualTo("USER_NOT_ACTIVE");
        assertNothingProvisioned(userId);
        assertDeniedAudit(userId, "USER_NOT_ACTIVE", response);
    }

    static Stream<Arguments> unentitledSubscriptions() {
        return Stream.of(
                Arguments.of("PENDING", -1, null),
                Arguments.of("EXPIRED", -30, -1),
                Arguments.of("CANCELLED", -30, null),
                Arguments.of("ACTIVE", -30, -1), // ended
                Arguments.of("ACTIVE", 1, null), // not started yet
                Arguments.of(null, 0, null)); // no subscription at all
    }

    @ParameterizedTest(name = "subscription {0}, starts in {1} days, ends in {2} days")
    @MethodSource("unentitledSubscriptions")
    @DisplayName("AT-05: an existing tenant without an entitled subscription gets 403 and nothing new")
    void at05_refusesWithoutEntitledSubscription(String status, int startsInDays, Integer endsInDays) {
        UUID userId = data.user("Minh Tran", "INDIVIDUAL", "ACTIVE");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        TestData.Provisioned seeded = data.provisioned(userId, status, now.plusDays(startsInDays),
                endsInDays == null ? null : now.plusDays(endsInDays), "ACTIVE");

        Response response = provision(TestTokens.forUser(userId), UUID.randomUUID());

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.errorCode()).isEqualTo("SUBSCRIPTION_NOT_ACTIVE");
        assertThat(data.tenants(userId)).isOne();
        assertThat(data.subscriptions(userId)).isEqualTo(status == null ? 0 : 1);
        assertThat(data.workspaces(userId)).isOne();
        assertThat(data.memberships(userId)).isOne();
        assertThat(data.idempotencyKeys(userId)).isZero();
        assertDeniedAudit(userId, "SUBSCRIPTION_NOT_ACTIVE", response);
        assertThat(data.auditRows(userId).getFirst()).containsEntry("tenant_id", seeded.tenantId());
    }

    @Test
    @DisplayName("AT-06, AT-11: user, tenant and workspace IDs in the body or query string are ignored")
    void at06_at11_ignoresIdsFromTheRequest() {
        UUID otherUserId = data.user("Other User", "INDIVIDUAL", "ACTIVE");
        Response other = provision(TestTokens.forUser(otherUserId), UUID.randomUUID());
        assertThat(other.status()).isEqualTo(201);
        UUID otherTenantId = other.id("tenantId");
        UUID otherWorkspaceId = other.id("workspaceId");
        UUID callerId = data.user("Caller", "INDIVIDUAL", "ACTIVE");

        Response response = post(ENDPOINT + "?userId=" + otherUserId + "&tenantId=" + otherTenantId
                        + "&workspaceId=" + otherWorkspaceId,
                TestTokens.forUser(callerId), UUID.randomUUID().toString(), Map.of(), """
                        {"userId": "%s", "tenantId": "%s", "workspaceId": "%s", "role": "WORKSPACE_OWNER"}
                        """.formatted(otherUserId, otherTenantId, otherWorkspaceId));

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.id("tenantId")).isNotEqualTo(otherTenantId);
        assertThat(response.id("workspaceId")).isNotEqualTo(otherWorkspaceId);
        assertThat(data.row("tenants", response.id("tenantId"))).containsEntry("created_by_user_id", callerId);
        assertThat(data.isMember(otherWorkspaceId, callerId)).isFalse();
        assertProvisionedOnce(callerId);
        assertProvisionedOnce(otherUserId);
    }

    @Test
    @DisplayName("AT-07: the same Idempotency-Key gets the first response again and creates nothing more")
    void at07_replaysSameIdempotencyKey() {
        UUID userId = data.user("Thu Vo", "INDIVIDUAL", "ACTIVE");
        String token = TestTokens.forUser(userId);
        UUID key = UUID.randomUUID();

        Response first = provision(token, key);
        Response second = provision(token, key);

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(201);
        assertThat(second.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.data()).isEqualTo(first.data());
        assertProvisionedOnce(userId);
        assertThat(data.auditRows(userId)).singleElement().satisfies(row -> assertThat(row).containsEntry("outcome", "SUCCESS"));
    }

    @Test
    @DisplayName("AT-08: a new Idempotency-Key after provisioning gets 200 with the existing workspace")
    void at08_returnsExistingWorkspaceForNewKey() {
        UUID userId = data.user("Bao Dang", "INDIVIDUAL", "ACTIVE");
        String token = TestTokens.forUser(userId);

        Response first = provision(token, UUID.randomUUID());
        Response second = provision(token, UUID.randomUUID());

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.header("Idempotent-Replayed")).isNull();
        assertThat(second.data()).isEqualTo(first.data());
        assertProvisionedOnce(userId);
    }

    @Test
    @DisplayName("AT-09: two concurrent first requests create exactly one tenant and workspace")
    void at09_concurrentRequestsCreateOneWorkspace() throws Exception {
        UUID userId = data.user("Khanh Ho", "INDIVIDUAL", "ACTIVE");
        String token = TestTokens.forUser(userId);
        // Hold both requests after their "does a tenant exist?" check until both have made it,
        // so both go on to insert: the worst interleaving, made certain.
        CountDownLatch bothChecked = new CountDownLatch(2);
        AtomicInteger timedOut = new AtomicInteger();
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            if (userId.equals(invocation.getArgument(0))) {
                bothChecked.countDown();
                if (!bothChecked.await(10, TimeUnit.SECONDS)) {
                    timedOut.incrementAndGet();
                }
            }
            return result;
        }).when(tenants).findOpenIndividualTenant(any());

        List<Response> responses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Response> first = pool.submit(() -> provision(token, UUID.randomUUID()));
            Future<Response> second = pool.submit(() -> provision(token, UUID.randomUUID()));
            responses = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
        }

        assertThat(timedOut).as("both requests passed the existence check together").hasValue(0);
        assertThat(responses).extracting(Response::status).containsExactlyInAnyOrder(201, 200);
        assertThat(responses).extracting(response -> response.id("workspaceId")).containsOnly(responses.getFirst().id("workspaceId"));
        assertThat(data.tenants(userId)).isOne();
        assertThat(data.subscriptions(userId)).isOne();
        assertThat(data.workspaces(userId)).isOne();
        assertThat(data.memberships(userId)).isOne();
        assertThat(data.idempotencyKeys(userId)).isOne();
        assertThat(data.auditRows(userId)).singleElement().satisfies(row -> assertThat(row).containsEntry("outcome", "SUCCESS"));
    }

    @Test
    @DisplayName("AT-10: a failure part-way leaves no rows behind, is audited, and a retry succeeds")
    void at10_rollsBackOnFailure() {
        UUID userId = data.user("Nam Bui", "INDIVIDUAL", "ACTIVE");
        String token = TestTokens.forUser(userId);
        UUID key = UUID.randomUUID();
        // The membership insert comes after the tenant, subscription and workspace inserts.
        doThrow(new DataAccessResourceFailureException("simulated outage")).doCallRealMethod()
                .when(memberships).insertActiveOwner(any(), eq(userId), any());

        Response failed = provision(token, key);

        assertThat(failed.status()).isEqualTo(500);
        assertThat(failed.errorCode()).isEqualTo("INTERNAL_ERROR");
        assertThat(failed.body().toString()).doesNotContain("simulated outage", "Exception", "SQL");
        assertNothingProvisioned(userId);
        assertThat(data.auditRows(userId)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("outcome", "FAILURE")
                .containsEntry("reason_code", "INTERNAL_ERROR")
                .containsEntry("correlation_id", failed.header("X-Correlation-Id")));

        Response retried = provision(token, key);

        assertThat(retried.status()).isEqualTo(201);
        assertThat(retried.header("Idempotent-Replayed")).isNull();
        assertProvisionedOnce(userId);
    }

    @Test
    @DisplayName("AT-12: success is audited with the IDs and the caller's correlation ID")
    void at12_auditsSuccessWithCorrelationId() {
        UUID userId = data.user("Linh Do", "INDIVIDUAL", "ACTIVE");
        String correlationId = UUID.randomUUID().toString();

        Response response = post(ENDPOINT, TestTokens.forUser(userId), UUID.randomUUID().toString(),
                Map.of("X-Correlation-Id", correlationId), null);

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.header("X-Correlation-Id")).isEqualTo(correlationId);
        assertThat(response.body().path("meta").path("correlationId").asString()).isEqualTo(correlationId);
        UUID workspaceId = response.id("workspaceId");
        assertThat(data.auditRows(userId)).singleElement().satisfies(row -> {
            assertThat(row)
                    .containsEntry("actor_user_id", userId)
                    .containsEntry("tenant_id", response.id("tenantId"))
                    .containsEntry("workspace_id", workspaceId)
                    .containsEntry("action", "PERSONAL_WORKSPACE_PROVISION")
                    .containsEntry("resource_type", "WORKSPACE")
                    .containsEntry("resource_id", workspaceId)
                    .containsEntry("outcome", "SUCCESS")
                    .containsEntry("correlation_id", correlationId);
            assertThat(row.get("reason_code")).isNull();
            assertThat(row.get("occurred_at")).isNotNull();
        });
    }

    @Test
    @DisplayName("AT-12: a correlation ID that is not a UUID is replaced, not echoed")
    void at12_replacesInvalidCorrelationId() {
        Response response = post(ENDPOINT, null, UUID.randomUUID().toString(),
                Map.of("X-Correlation-Id", "<script>alert(1)</script>"), null);

        assertThat(response.status()).isEqualTo(401);
        String correlationId = response.header("X-Correlation-Id");
        assertThat(Uuids.parseCanonical(correlationId)).isPresent();
        assertThat(response.body().path("error").path("correlationId").asString()).isEqualTo(correlationId);
    }

    @Test
    @DisplayName("AT-13: logs carry correlation IDs but never tokens or the signing secret, even at TRACE")
    void at13_logsContainNoTokensOrSecrets(CapturedOutput output) {
        UUID userId = data.user("An Vu", "INDIVIDUAL", "ACTIVE");
        String token = TestTokens.forUser(userId);
        String forged = BadToken.WRONG_SECRET.forUser(userId);
        doThrow(new DataAccessResourceFailureException("simulated outage")).doCallRealMethod()
                .when(memberships).insertActiveOwner(any(), eq(userId), any());
        List<String> verboseLoggers = List.of("org.springframework.security", "org.springframework.web", "com.skydx");
        verboseLoggers.forEach(logger -> loggingSystem.setLogLevel(logger, LogLevel.TRACE));
        Response failed;
        try {
            failed = provision(token, UUID.randomUUID()); // logs an error with a stack trace
            assertThat(provision(token, UUID.randomUUID()).status()).isEqualTo(201);
            assertThat(provision(forged, UUID.randomUUID()).status()).isEqualTo(401);
        } finally {
            verboseLoggers.forEach(logger -> loggingSystem.setLogLevel(logger, null));
        }

        assertThat(failed.status()).isEqualTo(500);
        assertThat(output).contains("simulated outage").contains(failed.header("X-Correlation-Id"));
        assertThat(output).doesNotContain(token, forged, TestTokens.SECRET);
        assertThat(output).doesNotContain(signatureOf(token), signatureOf(forged));
    }

    @ParameterizedTest(name = "[{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {"not-a-uuid", "1-2-3-4-5", "{0f8fad5b-d9cb-469f-a165-70867728950e}"})
    @DisplayName("Idempotency-Key must be present and a canonical UUID (400)")
    void requiresCanonicalIdempotencyKey(String key) {
        UUID userId = data.user("Tam Ngo", "INDIVIDUAL", "ACTIVE");

        Response response = post(ENDPOINT, TestTokens.forUser(userId), key, Map.of(), null);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.errorCode())
                .isEqualTo(key == null || key.isBlank() ? "IDEMPOTENCY_KEY_REQUIRED" : "IDEMPOTENCY_KEY_INVALID");
        assertNothingProvisioned(userId);
    }

    @Test
    @DisplayName("Idempotency-Keys belong to one user: another user's same key provisions their own")
    void scopesIdempotencyKeysToTheUser() {
        UUID key = UUID.randomUUID();
        UUID firstUserId = data.user("First", "INDIVIDUAL", "ACTIVE");
        UUID secondUserId = data.user("Second", "INDIVIDUAL", "ACTIVE");

        Response first = provision(TestTokens.forUser(firstUserId), key);
        Response second = provision(TestTokens.forUser(secondUserId), key);

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(201);
        assertThat(second.header("Idempotent-Replayed")).isNull();
        assertThat(second.id("workspaceId")).isNotEqualTo(first.id("workspaceId"));
        assertProvisionedOnce(firstUserId);
        assertProvisionedOnce(secondUserId);
    }

    @Test
    @DisplayName("A suspended personal workspace is a 409 conflict, not a second workspace")
    void suspendedWorkspaceIsAConflict() {
        UUID userId = data.user("Yen Ly", "INDIVIDUAL", "ACTIVE");
        data.provisioned(userId, "ACTIVE", OffsetDateTime.now(ZoneOffset.UTC).minusDays(1), null, "SUSPENDED");

        Response response = provision(TestTokens.forUser(userId), UUID.randomUUID());

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.errorCode()).isEqualTo("PROVISIONING_CONFLICT");
        assertThat(data.workspaces(userId)).isOne();
        assertThat(data.tenants(userId)).isOne();
        assertDeniedAudit(userId, "PROVISIONING_CONFLICT", response);
    }

    @Test
    @DisplayName("A suspended tenant is a 409 conflict")
    void suspendedTenantIsAConflict() {
        UUID userId = data.user("Duc Mai", "INDIVIDUAL", "ACTIVE");
        TestData.Provisioned seeded = data.provisioned(userId, "ACTIVE",
                OffsetDateTime.now(ZoneOffset.UTC).minusDays(1), null, "ACTIVE");
        data.setTenantStatus(seeded.tenantId(), "SUSPENDED");

        Response response = provision(TestTokens.forUser(userId), UUID.randomUUID());

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.errorCode()).isEqualTo("PROVISIONING_CONFLICT");
        assertThat(data.tenants(userId)).isOne();
        assertDeniedAudit(userId, "PROVISIONING_CONFLICT", response);
    }

    @Test
    @DisplayName("Deny by default: paths outside the allowlist need a token and are then refused")
    void deniesUnlistedPaths() {
        UUID userId = data.user("Hung Cao", "INDIVIDUAL", "ACTIVE");

        assertThat(get("/api/internal/anything", null).status()).isEqualTo(401);
        Response withToken = get("/api/internal/anything", TestTokens.forUser(userId));
        assertThat(withToken.status()).isEqualTo(403);
        assertThat(withToken.errorCode()).isEqualTo("ACCESS_DENIED");
    }

    @Test
    @DisplayName("The public RFC 9728 metadata does not claim certificate-bound tokens")
    void protectedResourceMetadataIsAccurate() {
        Response response = get("/.well-known/oauth-protected-resource", null);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body().path("bearer_methods_supported").toString()).isEqualTo("[\"header\"]");
        assertThat(response.body().path("tls_client_certificate_bound_access_tokens").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("LEGACY: the prototype property list stays open without a token, as agreed for now")
    void legacyPropertyListStaysOpen() {
        assertThat(get("/api/properties", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("audit_logs is append-only: UPDATE and DELETE are rejected by the database")
    void auditLogIsAppendOnly() {
        UUID userId = data.user("Phuong Ta", "INDIVIDUAL", "ACTIVE");
        assertThat(provision(TestTokens.forUser(userId), UUID.randomUUID()).status()).isEqualTo(201);
        long auditId = jdbc.sql("SELECT id FROM audit_logs WHERE actor_user_id = :user")
                .param("user", userId).query(Long.class).single();

        assertThatThrownBy(() -> jdbc.sql("UPDATE audit_logs SET outcome = 'DENIED' WHERE id = :id")
                .param("id", auditId).update())
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("audit_logs is append-only");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_logs WHERE id = :id").param("id", auditId).update())
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("audit_logs is append-only");
        assertThat(data.auditRows(userId)).singleElement().satisfies(row -> assertThat(row).containsEntry("outcome", "SUCCESS"));
    }

    // ---- helpers ----

    private void assertNothingProvisioned(UUID userId) {
        assertThat(data.tenants(userId)).as("tenants").isZero();
        assertThat(data.subscriptions(userId)).as("subscriptions").isZero();
        assertThat(data.workspaces(userId)).as("workspaces").isZero();
        assertThat(data.memberships(userId)).as("memberships").isZero();
        assertThat(data.idempotencyKeys(userId)).as("idempotency keys").isZero();
    }

    private void assertProvisionedOnce(UUID userId) {
        assertThat(data.tenants(userId)).as("tenants").isOne();
        assertThat(data.subscriptions(userId)).as("subscriptions").isOne();
        assertThat(data.workspaces(userId)).as("workspaces").isOne();
        assertThat(data.memberships(userId)).as("memberships").isOne();
        assertThat(data.idempotencyKeys(userId)).as("idempotency keys").isOne();
    }

    private void assertDeniedAudit(UUID userId, String reasonCode, Response response) {
        assertThat(data.auditRows(userId)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("action", "PERSONAL_WORKSPACE_PROVISION")
                .containsEntry("outcome", "DENIED")
                .containsEntry("reason_code", reasonCode)
                .containsEntry("correlation_id", response.header("X-Correlation-Id")));
    }

    private static String signatureOf(String jwt) {
        return jwt.substring(jwt.lastIndexOf('.') + 1);
    }

    private Response provision(String token, UUID idempotencyKey) {
        return post(ENDPOINT, token, idempotencyKey.toString(), Map.of(), null);
    }

    private Response post(String pathAndQuery, String token, String idempotencyKey, Map<String, String> headers,
                          String jsonBody) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
                .timeout(Duration.ofSeconds(30))
                .POST(jsonBody == null ? BodyPublishers.noBody() : BodyPublishers.ofString(jsonBody));
        if (jsonBody != null) {
            request.header("Content-Type", "application/json");
        }
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return send(request, token, headers);
    }

    private Response get(String path, String token) {
        return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30)).GET(), token, Map.of());
    }

    private static Response send(HttpRequest.Builder request, String token, Map<String, String> headers) {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        headers.forEach(request::header);
        try {
            var response = HTTP.send(request.build(), BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode body = response.body().isBlank() ? MissingNode.getInstance() : JSON.readTree(response.body());
            return new Response(response.statusCode(), response.headers(), body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Response(int status, HttpHeaders headers, JsonNode body) {

        String header(String name) {
            return headers.firstValue(name).orElse(null);
        }

        JsonNode data() {
            return body.path("data");
        }

        String errorCode() {
            return body.path("error").path("code").asString();
        }

        UUID id(String field) {
            return UUID.fromString(data().path(field).asString());
        }
    }

    /** AT-02: every way a token can be missing or unusable. */
    enum BadToken {
        MISSING {
            @Override
            String forUser(UUID userId) {
                return null;
            }
        },
        NOT_A_JWT {
            @Override
            String forUser(UUID userId) {
                return "not-a-jwt";
            }
        },
        WRONG_SECRET {
            @Override
            String forUser(UUID userId) {
                return TestTokens.sign(claims(userId).build(), "a-different-secret-that-is-also-32-bytes-or-more");
            }
        },
        WRONG_ALGORITHM {
            @Override
            String forUser(UUID userId) {
                // Right secret, but HS384: only HS256 is accepted.
                try {
                    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS384).type(JOSEObjectType.JWT).build(),
                            claims(userId).build());
                    jwt.sign(new MACSigner(TestTokens.SECRET.getBytes(StandardCharsets.UTF_8)));
                    return jwt.serialize();
                } catch (com.nimbusds.jose.JOSEException e) {
                    throw new IllegalStateException(e);
                }
            }
        },
        UNSIGNED {
            @Override
            String forUser(UUID userId) {
                Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
                String header = base64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
                String payload = base64.encodeToString(claims(userId).build().toString().getBytes(StandardCharsets.UTF_8));
                return header + "." + payload + ".";
            }
        },
        EXPIRED {
            @Override
            String forUser(UUID userId) {
                // Well past the validator's 60 seconds of allowed clock skew.
                Instant past = Instant.now().minus(Duration.ofMinutes(20));
                return TestTokens.sign(claims(userId).issueTime(Date.from(past))
                        .expirationTime(Date.from(past.plus(Duration.ofMinutes(10)))).build(), TestTokens.SECRET);
            }
        },
        NO_EXPIRY {
            @Override
            String forUser(UUID userId) {
                return TestTokens.sign(claims(userId).expirationTime(null).build(), TestTokens.SECRET);
            }
        },
        NOT_YET_VALID {
            @Override
            String forUser(UUID userId) {
                return TestTokens.sign(claims(userId).notBeforeTime(Date.from(Instant.now().plus(Duration.ofMinutes(10))))
                        .build(), TestTokens.SECRET);
            }
        },
        SUBJECT_NOT_A_UUID {
            @Override
            String forUser(UUID userId) {
                return TestTokens.sign(claims(userId).subject("user-" + userId.toString().substring(0, 8)).build(),
                        TestTokens.SECRET);
            }
        },
        UNKNOWN_USER {
            @Override
            String forUser(UUID userId) {
                // Correctly signed, but for a user ID that does not exist.
                return TestTokens.forUser(UUID.randomUUID());
            }
        };

        abstract String forUser(UUID userId);

        static JWTClaimsSet.Builder claims(UUID userId) {
            Instant now = Instant.now();
            return new JWTClaimsSet.Builder()
                    .subject(userId.toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(Duration.ofMinutes(10))));
        }
    }
}
