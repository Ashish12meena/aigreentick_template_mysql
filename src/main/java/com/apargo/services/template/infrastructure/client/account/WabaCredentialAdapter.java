package com.apargo.services.template.infrastructure.client.account;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.client.AccessTokenIdentifier;
import com.apargo.services.template.application.dto.client.TemplateInsightsAccess;
import com.apargo.services.template.application.dto.client.WhatsappAccountCredentials;
import com.apargo.services.template.application.port.out.WabaCredentialPort;
import com.apargo.services.template.common.constant.ApiHeaders;
import com.apargo.services.template.common.exception.WhatsappCredentialsNotFoundException;
import com.apargo.services.template.infrastructure.config.WebClientConfig;
import com.apargo.services.template.infrastructure.config.properties.WabaServiceProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * Resolves WhatsApp Business Account credentials from waba-service.
 *
 * <h2>Authorization and retrieval are one operation</h2>
 *
 * waba-service answers {@code 404} when the WABA is outside the caller's
 * org/project — deliberately, so that "exists but is not yours" is
 * indistinguishable from "does not exist". This adapter therefore does not
 * check entitlement separately; there is no check-then-use window to race.
 *
 * <h2>Why every failure becomes one exception type</h2>
 *
 * A caller of this port can do exactly one thing when a credential cannot be
 * resolved: abandon the operation and report an upstream failure. Preserving
 * the distinction between "404 from waba-service", "connection refused" and
 * "malformed response" in the <em>type</em> would give call sites a choice
 * they have no use for. The distinction is preserved where it is actually
 * needed — in the log line — and
 * {@link WhatsappCredentialsNotFoundException} maps to {@code 502}, which
 * correctly attributes the failure to the upstream rather than to the
 * caller's request.
 *
 * <h2>Logging discipline</h2>
 *
 * Nothing here logs the token, any prefix or suffix of it, or its length. A
 * token fragment in a log is still a token fragment in whatever aggregator
 * ships those logs.
 */
@Slf4j
@Component
public class WabaCredentialAdapter implements WabaCredentialPort {

    private static final ParameterizedTypeReference<WabaApiEnvelope<WabaCredentialsResponse>> ENVELOPE_TYPE =
            new ParameterizedTypeReference<>() {};

    private final WebClient webClient;
    private final WabaServiceProperties properties;
    private final WabaCredentialsMapper mapper;
    private final TemplateRoutePolicy routePolicy;

    public WabaCredentialAdapter(
            @Qualifier(WebClientConfig.WABA_WEB_CLIENT) WebClient webClient,
            WabaServiceProperties properties,
            WabaCredentialsMapper mapper,
            TemplateRoutePolicy routePolicy) {
        this.webClient = webClient;
        this.properties = properties;
        this.mapper = mapper;
        this.routePolicy = routePolicy;
    }

    /** The Meta token plus the route for template create and delete (doc 47 R4). */
    @Override
    public AccessTokenIdentifier getWhatsappAccountWabaAccessToken(String wabaId, TenantScope tenant) {
        return routePolicy.route(wabaId, fetchResponse(wabaId, tenant));
    }

    @Override
    public WhatsappAccountCredentials getWhatsappAccountAppAccessToken(String wabaId, TenantScope tenant) {
        return mapper.toWhatsappAccountCredentials(fetchResponse(wabaId, tenant));
    }

    @Override
    public TemplateInsightsAccess getTemplateInsightsAccess(String wabaId, TenantScope tenant) {
        WabaCredentialsResponse response = fetchResponse(wabaId, tenant);
        return new TemplateInsightsAccess(response.getWabaAccountId(), response.getAccessToken(),
                response.getTemplateInsightsEnabledAt(), response.getCurrency());
    }

    /**
     * The single HTTP call every public method shares.
     *
     * <p>The internal API key and the correlation header are attached
     * centrally by {@link WebClientConfig}, not here — every internal call
     * needs them, and an adapter that had to remember is an adapter that will
     * eventually forget. That is precisely what happened before: no key was
     * sent at all, which worked only because waba-service ships with
     * authentication disabled in its dev profile.
     */
    private WabaCredentialsResponse fetchResponse(String wabaId, TenantScope tenant) {
        log.debug("Resolving WABA credentials wabaId={} organizationId={} projectId={}",
                wabaId, tenant.organizationId(), tenant.projectId());

        try {
            WabaApiEnvelope<WabaCredentialsResponse> envelope = webClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path(properties.path(WabaServiceProperties.CREDENTIALS_BY_WABA))
                            .build(wabaId))
                    .header(ApiHeaders.ORG_ID, String.valueOf(tenant.organizationId()))
                    .header(ApiHeaders.PROJECT_ID, String.valueOf(tenant.projectId()))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, clientResponse -> clientResponse
                            .bodyToMono(String.class)
                            .defaultIfEmpty("")
                            .map(body -> new WhatsappCredentialsNotFoundException(
                                    "waba-service returned " + clientResponse.statusCode().value()
                                            + " for wabaId=" + wabaId + ": " + body)))
                    .bodyToMono(ENVELOPE_TYPE)
                    .block();

            // waba-service wraps the payload in the API Standard envelope;
            // the credential itself lives under "data".
            if (envelope == null || !envelope.succeeded()) {
                throw new WhatsappCredentialsNotFoundException(
                        "waba-service returned an unsuccessful envelope for wabaId=" + wabaId
                                + (envelope == null ? " (empty body)"
                                        : " code=" + envelope.getCode() + " message=" + envelope.getMessage()));
            }
            WabaCredentialsResponse response = envelope.getData();

            if (response == null || response.getAccessToken() == null || response.getAccessToken().isBlank()) {
                throw new WhatsappCredentialsNotFoundException(
                        "waba-service returned no usable access token for wabaId=" + wabaId);
            }

            log.debug("Resolved WABA credentials wabaId={} provider={}", wabaId, response.getProvider());
            return response;

        } catch (WhatsappCredentialsNotFoundException ex) {
            // Already carries the upstream status and body - do not re-wrap.
            throw ex;
        } catch (WebClientResponseException ex) {
            log.error("waba-service HTTP error wabaId={} status={}", wabaId, ex.getStatusCode().value(), ex);
            throw new WhatsappCredentialsNotFoundException(
                    "waba-service call failed for wabaId=" + wabaId
                            + " (HTTP " + ex.getStatusCode().value() + ")");
        } catch (Exception ex) {
            log.error("Unexpected error resolving WABA credentials wabaId={}", wabaId, ex);
            throw new WhatsappCredentialsNotFoundException(
                    "Unexpected error resolving WABA credentials for wabaId=" + wabaId);
        }
    }
}
