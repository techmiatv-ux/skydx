package com.skydx.api.identity;

import java.util.UUID;

/** A platform user, as far as P0-01A needs one. EPIC-200 owns registration and login. */
public record UserAccount(UUID id, String displayName, AccountType accountType, Status status) {

    public enum AccountType {
        INDIVIDUAL, BUSINESS
    }

    public enum Status {
        ACTIVE, SUSPENDED, CLOSED
    }
}
