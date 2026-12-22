package com.apargo.services.template.infrastructure.config;

import org.springframework.cloud.openfeign.CircuitBreakerNameResolver;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.clientconfig.HttpClient5FeignConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Settings shared by every Feign client of this service (doc 106 section D.1).
 *
 * <p>Each client's own headers and decoder live in its per-client configuration class, such as
 * {@code WabaFeignConfig}, which is deliberately not a {@code @Configuration}: component scanning
 * would otherwise apply it to every client and send one service's key to another.
 */
@Configuration
@EnableFeignClients(basePackages = "com.apargo.services.template.infrastructure.client")
public class FeignConfig {

    /**
     * One breaker and one concurrency limit per client, named after its {@code contextId}. The
     * library default is one per method, so a failing service would need many breakers to open.
     */
    @Bean
    CircuitBreakerNameResolver circuitBreakerNameResolver() {
        return (clientName, target, method) -> clientName;
    }

    /**
     * The HTTP client must never resend a request by itself. By default it resends once after a
     * 503 or 429, even for a POST (doc 106 section E, trap 3).
     */
    @Bean
    HttpClient5FeignConfiguration.HttpClientBuilderCustomizer noAutomaticRetries() {
        return builder -> builder.disableAutomaticRetries();
    }
}
