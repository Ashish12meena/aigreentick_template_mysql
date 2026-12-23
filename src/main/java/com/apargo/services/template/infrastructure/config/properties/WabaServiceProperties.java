package com.apargo.services.template.infrastructure.config.properties;

import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Connection settings for waba-service — bound to {@code waba-service.*}.
 *
 * <p>No address: {@code WabaClient} finds waba-service through Eureka. The timeouts here are the
 * Feign client's ({@code spring.cloud.openfeign.client.config.waba}).
 *
 * <h2>Why the paths are a map</h2>
 *
 * A named map keeps the route out of Java while still failing loudly when a
 * key is missing, which is what {@link #path(String)} is for. The alternative
 * — a field per endpoint — means a code change every time a new call site
 * appears.
 *
 * <p>{@link #validate()} checks the required keys exist <em>at startup</em>.
 * Before this, a missing or misspelled key threw
 * {@link IllegalStateException} from {@link #path(String)} on the first
 * request that needed it, which surfaced as a {@code 500} on template create
 * in whichever environment had the typo — long after deployment.
 */
@Data
@Validated
@ConfigurationProperties(prefix = "waba-service")
public class WabaServiceProperties {

    /**
     * Key presented to waba-service in {@code X-Internal-Api-Key}. Blank means
     * {@code internal.api.api-key} is presented instead, which was the only
     * behaviour before this property existed.
     */
    private String apiKey;

    /** TCP connect timeout in milliseconds. */
    @Positive
    private int connectTimeout = 5000;

    /**
     * Socket read timeout in milliseconds. Credential resolution sits on the
     * template create/submit path, so this is deliberately short: a caller
     * waiting on a hung upstream is worse than a fast, clearly attributed
     * {@code 502}.
     */
    @Positive
    private int readTimeout = 10000;

    /** Named routes on waba-service. See {@link #path(String)}. */
    private Map<String, String> paths = new LinkedHashMap<>();

    /**
     * Route key for the WABA-scoped credential lookup. The value must point
     * at waba-service's internal surface,
     * {@code /internal/v1/waba-credentials/by-waba/{wabaId}}.
     */
    public static final String CREDENTIALS_BY_WABA = "credentials-by-waba";

    /** Route key for a business number by platform id: {@code /internal/v1/waba-phone-numbers/{id}}. */
    public static final String PHONE_NUMBER_BY_ID = "phone-number-by-id";

    /** Route key for a WABA account by platform id: {@code /internal/v1/waba-accounts/{id}}. */
    public static final String WABA_ACCOUNT_BY_ID = "waba-account-by-id";

    /**
     * Resolves a named path.
     *
     * @throws IllegalStateException if the key is absent — a typo in YAML must
     *                               not silently become a request to {@code null}
     */
    public String path(String key) {
        String value = paths.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "Missing waba-service path config for key '" + key + "'. Known keys: " + paths.keySet());
        }
        return value;
    }

    @PostConstruct
    void validate() {
        // Touch every required key now so a misconfiguration fails the
        // deployment rather than the first template create that needs it.
        path(CREDENTIALS_BY_WABA);
        path(PHONE_NUMBER_BY_ID);
        path(WABA_ACCOUNT_BY_ID);
    }
}
