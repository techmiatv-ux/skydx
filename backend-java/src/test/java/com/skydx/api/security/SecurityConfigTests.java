package com.skydx.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SecurityConfigTests {

    private final SecurityConfig config = new SecurityConfig();

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"${SKYDX_JWT_SECRET}", "only-31-bytes-long-secret-value"})
    void refusesToStartWithoutAStrongEnoughSecret(String secret) {
        assertThatThrownBy(() -> config.jwtDecoder(new JwtProperties(secret, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SKYDX_JWT_SECRET");
    }

    @Test
    void startsWithA32ByteSecret() {
        assertThat(config.jwtDecoder(new JwtProperties("a".repeat(32), ""))).isNotNull();
    }

    @Test
    void neverPrintsTheSecret() {
        assertThat(new JwtProperties("super-secret-value-for-this-test-only", "skydx").toString())
                .doesNotContain("super-secret")
                .contains("skydx");
    }
}
