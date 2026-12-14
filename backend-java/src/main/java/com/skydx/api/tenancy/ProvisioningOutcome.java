package com.skydx.api.tenancy;

public record ProvisioningOutcome(Kind kind, PersonalWorkspaceView workspace) {

    public enum Kind {
        /** Provisioned by this request: 201. */
        CREATED,
        /** Provisioned earlier: 200 with the existing resources (BR-10, AT-08). */
        EXISTING,
        /** Same Idempotency-Key as an earlier successful request: its 201 is replayed (BR-09, AT-07). */
        REPLAYED
    }
}
