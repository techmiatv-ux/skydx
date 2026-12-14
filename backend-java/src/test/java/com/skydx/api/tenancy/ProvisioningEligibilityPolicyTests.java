package com.skydx.api.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.skydx.api.identity.UserAccount;
import com.skydx.api.identity.UserAccount.AccountType;
import com.skydx.api.identity.UserAccount.Status;
import com.skydx.api.web.ApiException;
import com.skydx.api.web.ErrorCode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ProvisioningEligibilityPolicyTests {

    private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");

    private final ProvisioningEligibilityPolicy policy = new ProvisioningEligibilityPolicy();

    @Test
    void allowsActiveIndividualUser() {
        assertThatCode(() -> policy.checkUser(user(AccountType.INDIVIDUAL, Status.ACTIVE))).doesNotThrowAnyException();
    }

    @Test
    void refusesBusinessAccount() {
        assertRefused(user(AccountType.BUSINESS, Status.ACTIVE), ErrorCode.ACCOUNT_TYPE_NOT_ALLOWED);
    }

    @ParameterizedTest
    @CsvSource({"INDIVIDUAL, SUSPENDED", "INDIVIDUAL, CLOSED", "BUSINESS, SUSPENDED", "BUSINESS, CLOSED"})
    void refusesInactiveUserBeforeCheckingAccountType(AccountType accountType, Status status) {
        assertRefused(user(accountType, status), ErrorCode.USER_NOT_ACTIVE);
    }

    @Test
    void entitledWhenActiveStartedAndWithoutEndDate() {
        assertThat(policy.isEntitled(subscription("ACTIVE", -30, null), NOW)).isTrue();
    }

    @Test
    void entitledWhenActiveAndEndDateIsAhead() {
        assertThat(policy.isEntitled(subscription("ACTIVE", -30, 30), NOW)).isTrue();
    }

    @Test
    void entitledFromTheStartInstant() {
        assertThat(policy.isEntitled(subscriptionAt("ACTIVE", NOW, null), NOW)).isTrue();
    }

    @Test
    void notEntitledFromTheEndInstant() {
        assertThat(policy.isEntitled(subscriptionAt("ACTIVE", NOW.minusSeconds(60), NOW), NOW)).isFalse();
    }

    @Test
    void notEntitledBeforeTheStart() {
        assertThat(policy.isEntitled(subscription("ACTIVE", 1, null), NOW)).isFalse();
    }

    @Test
    void notEntitledAfterTheEnd() {
        assertThat(policy.isEntitled(subscription("ACTIVE", -30, -1), NOW)).isFalse();
    }

    @Test
    void notEntitledWithoutSubscription() {
        assertThat(policy.isEntitled(null, NOW)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "EXPIRED", "CANCELLED"})
    void notEntitledUnlessActive(String status) {
        assertThat(policy.isEntitled(subscription(status, -30, null), NOW)).isFalse();
    }

    private void assertRefused(UserAccount user, ErrorCode expected) {
        assertThatThrownBy(() -> policy.checkUser(user))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(expected));
    }

    private static UserAccount user(AccountType accountType, Status status) {
        return new UserAccount(UUID.randomUUID(), "Test User", accountType, status);
    }

    private static SubscriptionRepository.Subscription subscription(String status, int startsInDays, Integer endsInDays) {
        return subscriptionAt(status, NOW.plusSeconds(startsInDays * 86_400L),
                endsInDays == null ? null : NOW.plusSeconds(endsInDays * 86_400L));
    }

    private static SubscriptionRepository.Subscription subscriptionAt(String status, Instant startsAt, Instant endsAt) {
        return new SubscriptionRepository.Subscription(UUID.randomUUID(), "INDIVIDUAL_PILOT", status,
                startsAt.atOffset(ZoneOffset.UTC), endsAt == null ? null : OffsetDateTime.ofInstant(endsAt, ZoneOffset.UTC));
    }
}
