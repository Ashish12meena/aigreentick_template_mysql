package com.apargo.services.template.infrastructure.client.account;

import com.apargo.services.template.common.constant.ApiHeaders;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * waba-service's internal API, as this service uses it.
 *
 * <p>{@code name} is waba's Eureka ID; {@code contextId} names this client's settings
 * ({@code spring.cloud.openfeign.client.config.waba}), circuit breaker and concurrency limit.
 * Internal credentials, request id, user and {@code traceparent} are added by
 * {@link WabaFeignConfig}; the tenant is passed on every call, because a background job has no
 * web request to take it from.
 */
@FeignClient(name = "waba-service", contextId = "waba", configuration = WabaFeignConfig.class)
public interface WabaClient {

    /** {@code GET /internal/v1/waba-credentials/by-waba/{wabaId}}. The path is configurable. */
    @GetMapping(value = "${waba-service.paths.credentials-by-waba}", produces = MediaType.APPLICATION_JSON_VALUE)
    WabaApiEnvelope<WabaCredentialsResponse> credentialsByWaba(
            @PathVariable("wabaId") String wabaId,
            @RequestHeader(ApiHeaders.ORG_ID) Long organizationId,
            @RequestHeader(ApiHeaders.PROJECT_ID) Long projectId);

    /** {@code GET /internal/v1/waba-phone-numbers/{id}}: org-scoped, 404 for another org's number. */
    @GetMapping(value = "${waba-service.paths.phone-number-by-id}", produces = MediaType.APPLICATION_JSON_VALUE)
    WabaApiEnvelope<WabaPhoneNumberRefResponse> phoneNumberById(
            @PathVariable("id") Long id,
            @RequestHeader(ApiHeaders.ORG_ID) Long organizationId);

    /** {@code GET /internal/v1/waba-accounts/{id}}: org-scoped, 404 for another org's account. */
    @GetMapping(value = "${waba-service.paths.waba-account-by-id}", produces = MediaType.APPLICATION_JSON_VALUE)
    WabaApiEnvelope<WabaAccountRefResponse> wabaAccountById(
            @PathVariable("id") Long id,
            @RequestHeader(ApiHeaders.ORG_ID) Long organizationId);
}
