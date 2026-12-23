package com.apargo.services.template.infrastructure.client.account;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.port.out.WabaNumberDirectoryPort;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.ExternalServiceException;
import com.apargo.services.template.common.exception.ResourceNotFoundException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * A business number's WABA, in two calls to waba-service: the number (whose it is, which account),
 * then the account (Meta's WABA id). Both go through {@link WabaClient}, with its breaker and limit.
 *
 * <p>A 404 from either call, a number of another organisation, or one the project may not use are
 * all {@code PHONE_NUMBER_NOT_IN_PROJECT}: the caller cannot tell "not yours" from "does not
 * exist", as everywhere else. Anything else waba-service does is a 502 {@code DEPENDENCY_FAILURE}.
 */
@Slf4j
@Component
public class WabaNumberDirectoryAdapter implements WabaNumberDirectoryPort {

    private final WabaClient wabaClient;

    public WabaNumberDirectoryAdapter(WabaClient wabaClient) {
        this.wabaClient = wabaClient;
    }

    @Override
    public String wabaIdOfNumber(long wabaPhoneNumberId, TenantScope tenant) {
        WabaPhoneNumberRefResponse number = call(wabaPhoneNumberId, "phone number",
                () -> wabaClient.phoneNumberById(wabaPhoneNumberId, tenant.organizationId()));
        if (number == null || !tenant.organizationId().equals(number.getOrganizationId())
                || !number.usableFromProject(tenant.projectId()) || number.getWabaAccountId() == null) {
            throw notInProject(wabaPhoneNumberId);
        }
        WabaAccountRefResponse account = call(wabaPhoneNumberId, "WABA account",
                () -> wabaClient.wabaAccountById(number.getWabaAccountId(), tenant.organizationId()));
        if (account == null || account.getWabaId() == null || account.getWabaId().isBlank()) {
            throw notInProject(wabaPhoneNumberId);
        }
        return account.getWabaId();
    }

    /** The envelope's data; null on a 404 or an unsuccessful envelope. */
    private <T> T call(long wabaPhoneNumberId, String what, Supplier<WabaApiEnvelope<T>> request) {
        WabaApiEnvelope<T> envelope;
        try {
            envelope = request.get();
        } catch (RuntimeException ex) {
            Throwable cause = ex instanceof NoFallbackAvailableException && ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof FeignException feign && feign.status() == 404) {
                return null;
            }
            log.warn("waba-service did not answer the {} lookup for wabaPhoneNumberId={} reason={}", what,
                    wabaPhoneNumberId, cause instanceof FeignException feign && feign.status() > 0
                            ? "status " + feign.status() : cause.getClass().getSimpleName());
            throw new ExternalServiceException("waba-service could not look up business number "
                    + wabaPhoneNumberId, cause);
        }
        return envelope == null || !envelope.succeeded() ? null : envelope.getData();
    }

    private static ResourceNotFoundException notInProject(long wabaPhoneNumberId) {
        return new ResourceNotFoundException(ErrorCode.PHONE_NUMBER_NOT_IN_PROJECT,
                "Business number " + wabaPhoneNumberId + " is not in this project");
    }
}
