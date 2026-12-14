package com.skydx.api;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ClockConfig {

    /** One clock for business timestamps, replaceable in tests. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
