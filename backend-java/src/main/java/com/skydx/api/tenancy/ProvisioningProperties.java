package com.skydx.api.tenancy;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param defaultPlanCode   plan of the subscription the onboarding transaction creates
 *                          (OD-03 option B: ACTIVE, no end date)
 * @param idempotencyKeyTtl how long an Idempotency-Key replays its first answer (OD-07)
 */
@ConfigurationProperties("skydx.provisioning")
public record ProvisioningProperties(
        @DefaultValue("INDIVIDUAL_PILOT") String defaultPlanCode,
        @DefaultValue("24h") Duration idempotencyKeyTtl) {
}
