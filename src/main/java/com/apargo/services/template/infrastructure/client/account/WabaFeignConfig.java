package com.apargo.services.template.infrastructure.client.account;

import com.apargo.services.template.common.constant.ApiHeaders;
import com.apargo.services.template.common.constant.InternalHeaders;
import com.apargo.services.template.common.constant.LogKeys;
import com.apargo.services.template.common.logging.TraceParent;
import com.apargo.services.template.infrastructure.config.properties.InternalApiProperties;
import com.apargo.services.template.infrastructure.config.properties.WabaServiceProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import feign.codec.Decoder;
import feign.optionals.OptionalDecoder;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.http.HttpMessageConverters;
import org.springframework.cloud.openfeign.support.ResponseEntityDecoder;
import org.springframework.cloud.openfeign.support.SpringDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.util.List;

/**
 * Headers and response decoding for {@link WabaClient} only.
 *
 * <p>Not a {@code @Configuration} on purpose: it is referenced from the {@code @FeignClient}
 * annotation, so it applies to this one client. Scanned as a component, it would apply to every
 * client and send waba's key to other services (doc 106 section D.3).
 */
public class WabaFeignConfig {

    /**
     * The internal credentials and the request context, on every call to waba-service.
     *
     * <p>Same headers as the WebClient this replaces: {@code X-Internal-Api-Key} (waba's own key when
     * {@code waba-service.api-key} is set, otherwise {@code internal.api.api-key}),
     * {@code X-Internal-Caller}, and from the MDC the request id, the user and {@code traceparent}.
     * The MDC is readable here because the circuit breaker runs the call on the caller's thread
     * ({@code disable-thread-pool: true}). A header already set on the call is left alone, and an
     * absent value is omitted rather than sent blank.
     */
    @Bean
    RequestInterceptor wabaInternalHeaders(WabaServiceProperties waba, InternalApiProperties internalApi) {
        String apiKey = waba.getApiKey() == null || waba.getApiKey().isBlank()
                ? internalApi.getApiKey()
                : waba.getApiKey();
        return template -> {
            template.header(InternalHeaders.API_KEY, apiKey);
            template.header(InternalHeaders.CALLER_SERVICE, InternalHeaders.THIS_SERVICE);
            forward(template, ApiHeaders.REQUEST_ID, MDC.get(LogKeys.REQUEST_ID));
            forward(template, ApiHeaders.USER_ID, MDC.get(LogKeys.USER_ID));
            String traceId = MDC.get(LogKeys.TRACE_ID);
            if (TraceParent.isValidTraceId(traceId)) {
                template.header(InternalHeaders.TRACEPARENT, TraceParent.format(traceId));
            }
        };
    }

    /**
     * Reads waba's camelCase JSON with a mapper of its own, as the WebClient did, so a later
     * {@code spring.jackson} change cannot alter how credentials decode. Unknown fields are
     * ignored: waba may add fields before this service knows them.
     */
    @Bean
    Decoder wabaDecoder() {
        ObjectMapper mapper = new ObjectMapper()
                .setPropertyNamingStrategy(PropertyNamingStrategies.LOWER_CAMEL_CASE)
                .findAndRegisterModules()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        HttpMessageConverters converters =
                new HttpMessageConverters(false, List.of(new MappingJackson2HttpMessageConverter(mapper)));
        return new OptionalDecoder(new ResponseEntityDecoder(new SpringDecoder(() -> converters)));
    }

    private static void forward(RequestTemplate template, String header, String value) {
        if (value != null && !value.isBlank() && !template.headers().containsKey(header)) {
            template.header(header, value);
        }
    }
}
