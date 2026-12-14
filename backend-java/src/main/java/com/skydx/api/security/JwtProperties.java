package com.skydx.api.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for validating access tokens (HS256-signed JWTs).
 *
 * @param secret HMAC key, at least 32 bytes; from SKYDX_JWT_SECRET
 * @param issuer when non-blank, the required value of the "iss" claim
 */
@ConfigurationProperties("skydx.security.jwt")
public record JwtProperties(String secret, String issuer) {

    /** Never print the secret, e.g. if the properties object ends up in a log line. */
    @Override
    public String toString() {
        return "JwtProperties[secret=<redacted>, issuer=" + issuer + "]";
    }
}
