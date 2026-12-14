package com.skydx.api.tenancy;

import com.skydx.api.identity.UserAccount;
import com.skydx.api.web.ApiException;
import com.skydx.api.web.ErrorCode;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Who may provision a Personal Workspace, kept free of I/O so it can be unit tested. */
@Component
public class ProvisioningEligibilityPolicy {

    /**
     * FR-03: the user must be ACTIVE (else 422, per the contract table in section 8) and have
     * account type INDIVIDUAL (else 403). Status is checked first.
     */
    public void checkUser(UserAccount user) {
        if (user.status() != UserAccount.Status.ACTIVE) {
            throw new ApiException(ErrorCode.USER_NOT_ACTIVE);
        }
        if (user.accountType() != UserAccount.AccountType.INDIVIDUAL) {
            throw new ApiException(ErrorCode.ACCOUNT_TYPE_NOT_ALLOWED);
        }
    }

    /** FR-04: ACTIVE and inside its validity window; a null end date means no end. */
    public boolean isEntitled(SubscriptionRepository.Subscription subscription, Instant now) {
        return subscription != null
                && "ACTIVE".equals(subscription.status())
                && !subscription.startsAt().toInstant().isAfter(now)
                && (subscription.endsAt() == null || subscription.endsAt().toInstant().isAfter(now));
    }
}
