package com.apargo.services.template.infrastructure.client.account;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.client.TemplateInsightsAccess;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.ExternalServiceException;
import com.apargo.services.template.common.exception.ResourceNotFoundException;
import com.apargo.services.template.common.exception.WhatsappCredentialsNotFoundException;
import com.apargo.services.template.infrastructure.config.FeignConfig;
import com.apargo.services.template.infrastructure.config.properties.InternalApiProperties;
import com.apargo.services.template.infrastructure.config.properties.WabaServiceProperties;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link WabaCredentialAdapter} through the real Feign client, against two local copies of a stand-in
 * waba-service, with this service's own {@code application.yaml}. This checks the settings in doc 106
 * sections C and E as configured, not as the library defaults them, plus the checklist in section H.
 *
 * <p>The copies are registered under {@code waba-service} with Spring Cloud's simple discovery client
 * instead of Eureka. The call path is the same one Eureka feeds: Feign, the load balancer, then the
 * HTTP client.
 */
@SpringBootTest(
        classes = WabaClientFeignTest.FeignOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                // No profile file, no Eureka server: only the base application.yaml and what is set here.
                "spring.profiles.active=feign-test",
                "eureka.client.enabled=false",
                "waba-service.api-key=waba-key-for-this-test",
                // Longer than the circuit breaker's own 1-second default limit (trap 2).
                "waba-service.read-timeout=2500",
        })
class WabaClientFeignTest {

    private static final TenantScope TENANT = new TenantScope(5L, 798L);
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String CREDENTIAL_JSON = """
            {"success":true,"status":200,"code":"OK","message":"ok","data":{
              "wabaAccountId":42,"wabaId":"WABA1","phoneNumberId":"PN1","accessToken":"token-1",
              "currency":"INR","provider":"META","somethingNew":"ignored"}}""";

    private static final HttpServer WABA = startWaba();
    private static final HttpServer WABA_2 = startWaba();
    private static final List<Received> RECEIVED = new CopyOnWriteArrayList<>();
    private static final AtomicReference<Responder> RESPONDER = new AtomicReference<>();

    @Autowired
    private WabaCredentialAdapter adapter;

    @Autowired
    private WabaNumberDirectoryAdapter numbers;

    @Autowired
    private Resilience4JCircuitBreakerFactory breakers;

    @MockitoBean
    private TemplateRoutePolicy routePolicy;

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            JpaRepositoriesAutoConfiguration.class,
            KafkaAutoConfiguration.class,
    })
    @EnableConfigurationProperties({WabaServiceProperties.class, InternalApiProperties.class})
    @Import({FeignConfig.class, WabaCredentialAdapter.class, WabaCredentialsMapper.class,
            WabaNumberDirectoryAdapter.class})
    static class FeignOnly {
    }

    @DynamicPropertySource
    static void wabaCopies(DynamicPropertyRegistry registry) {
        // What Eureka would list for waba-service. The yaml sets no address for the client.
        registry.add("spring.cloud.discovery.client.simple.instances.waba-service[0].uri", () -> uri(WABA));
        registry.add("spring.cloud.discovery.client.simple.instances.waba-service[1].uri", () -> uri(WABA_2));
    }

    @BeforeEach
    void reset() {
        RECEIVED.clear();
        RESPONDER.set(exchange -> respond(exchange, 200, CREDENTIAL_JSON));
        breakers.getCircuitBreakerRegistry().getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @AfterAll
    static void stopWaba() {
        WABA.stop(0);
        WABA_2.stop(0);
    }

    // ---------------------------------------------------------------- request and response

    @Test
    void sendsOneGetWithCredentialsTenantAndRequestContext() {
        MDC.put("requestId", "req-1");
        MDC.put("userId", "940");
        MDC.put("traceId", TRACE_ID);

        TemplateInsightsAccess access = adapter.getTemplateInsightsAccess("WABA1", TENANT);

        assertThat(access.wabaAccountId()).isEqualTo(42L);
        assertThat(access.accessToken()).isEqualTo("token-1");
        assertThat(access.currency()).isEqualTo("INR");

        assertThat(RECEIVED).hasSize(1);
        Received call = RECEIVED.get(0);
        assertThat(call.method()).isEqualTo("GET");
        assertThat(call.path()).isEqualTo("/internal/v1/waba-credentials/by-waba/WABA1");
        assertThat(call.header("X-Internal-Api-Key")).isEqualTo("waba-key-for-this-test");
        assertThat(call.header("X-Internal-Caller")).isEqualTo("template-service");
        assertThat(call.header("X-Org-Id")).isEqualTo("5");
        assertThat(call.header("X-Project-Id")).isEqualTo("798");
        assertThat(call.header("X-Request-Id")).isEqualTo("req-1");
        assertThat(call.header("X-User-Id")).isEqualTo("940");
        assertThat(call.header("traceparent")).startsWith("00-" + TRACE_ID + "-").endsWith("-01");
        assertThat(call.header("Accept")).contains("application/json");
    }

    @Test
    void omitsRequestContextThatIsNotSet() {
        adapter.getTemplateInsightsAccess("WABA1", TENANT);

        Received call = RECEIVED.get(0);
        assertThat(call.header("X-Request-Id")).isNull();
        assertThat(call.header("X-User-Id")).isNull();
        assertThat(call.header("traceparent")).isNull();
        assertThat(call.header("X-Org-Id")).isEqualTo("5");
    }

    @Test
    void traceReachesWabaFromABackgroundThread() throws Exception {
        // A scheduled job has no web request; its MDC must still be read on its own thread (trap 1).
        CompletableFuture.runAsync(() -> {
            MDC.put("traceId", TRACE_ID);
            try {
                adapter.getTemplateInsightsAccess("WABA1", TENANT);
            } finally {
                MDC.clear();
            }
        }).get(10, TimeUnit.SECONDS);

        assertThat(RECEIVED.get(0).header("traceparent")).startsWith("00-" + TRACE_ID + "-");
    }

    @Test
    void callsAreSharedBetweenTheCopiesOfWaba() {
        for (int i = 0; i < 4; i++) {
            adapter.getTemplateInsightsAccess("WABA1", TENANT);
        }

        assertThat(RECEIVED).extracting(Received::port)
                .containsOnly(WABA.getAddress().getPort(), WABA_2.getAddress().getPort())
                .filteredOn(port -> port == WABA.getAddress().getPort())
                .hasSize(2);
    }

    // ---------------------------------------------------------------- errors, same as before Feign

    @Test
    void errorStatusKeepsWabasStatusAndBody() {
        RESPONDER.set(exchange -> respond(exchange, 404, "{\"code\":\"NOT_FOUND\"}"));

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessage("waba-service returned 404 for wabaId=WABA1: {\"code\":\"NOT_FOUND\"}");
    }

    @Test
    void unsuccessfulEnvelopeIsReported() {
        RESPONDER.set(exchange -> respond(exchange, 200,
                "{\"success\":false,\"code\":\"WABA_DISABLED\",\"message\":\"disabled\"}"));

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessage("waba-service returned an unsuccessful envelope for wabaId=WABA1"
                        + " code=WABA_DISABLED message=disabled");
    }

    @Test
    void missingTokenIsReported() {
        RESPONDER.set(exchange -> respond(exchange, 200,
                "{\"success\":true,\"data\":{\"wabaAccountId\":42,\"accessToken\":\" \"}}"));

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessage("waba-service returned no usable access token for wabaId=WABA1");
    }

    @Test
    void a503IsSentOnlyOnce() {
        // By default the HTTP client resends after a 503 with Retry-After (trap 3).
        RESPONDER.set(exchange -> {
            exchange.getResponseHeaders().add("Retry-After", "1");
            respond(exchange, 503, "{}");
        });

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessageStartingWith("waba-service returned 503");
        assertThat(RECEIVED).hasSize(1);
    }

    // ---------------------------------------------------------------- slow and broken responses

    @Test
    void aResponseSlowerThanOneSecondButWithinTheReadTimeoutSucceeds() {
        // Fails if the circuit breaker's own 1-second limit is still on (trap 2).
        RESPONDER.set(exchange -> {
            sleep(1500);
            respond(exchange, 200, CREDENTIAL_JSON);
        });

        assertThat(adapter.getTemplateInsightsAccess("WABA1", TENANT).accessToken()).isEqualTo("token-1");
    }

    @Test
    void aResponseSlowerThanTheReadTimeoutFailsOnce() {
        RESPONDER.set(exchange -> {
            sleep(3500);
            respond(exchange, 200, CREDENTIAL_JSON);
        });

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessage("Unexpected error resolving WABA credentials for wabaId=WABA1");
        assertThat(RECEIVED).hasSize(1);
    }

    @Test
    void aResponseThatStopsHalfwayFails() {
        RESPONDER.set(exchange -> {
            byte[] body = CREDENTIAL_JSON.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            OutputStream out = exchange.getResponseBody();
            out.write(body, 0, body.length / 2);
            out.flush();
            // The server drops the connection with half the promised body unsent.
            throw new IOException("connection dropped by the test");
        });

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessage("Unexpected error resolving WABA credentials for wabaId=WABA1");
    }

    // ---------------------------------------------------------------- circuit breaker and limit

    @Test
    void manyNotFoundAnswersDoNotOpenTheBreaker() {
        // A 4xx is an answer from a working service (trap 7).
        RESPONDER.set(exchange -> respond(exchange, 404, "{}"));
        for (int i = 0; i < 30; i++) {
            assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                    .hasMessageStartingWith("waba-service returned 404");
        }

        RESPONDER.set(exchange -> respond(exchange, 200, CREDENTIAL_JSON));
        assertThat(adapter.getTemplateInsightsAccess("WABA1", TENANT).accessToken()).isEqualTo("token-1");
        assertThat(RECEIVED).hasSize(31);
        assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void repeatedServerErrorsOpenTheBreakerAndStopTheCalls() {
        RESPONDER.set(exchange -> respond(exchange, 500, "{}"));
        // minimum-number-of-calls is 20 and failure-rate-threshold 50 in application.yaml.
        for (int i = 0; i < 20; i++) {
            assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                    .hasMessageStartingWith("waba-service returned 500");
        }
        assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThatThrownBy(() -> adapter.getTemplateInsightsAccess("WABA1", TENANT))
                .isInstanceOf(WhatsappCredentialsNotFoundException.class)
                .hasMessage("Unexpected error resolving WABA credentials for wabaId=WABA1");
        assertThat(RECEIVED).hasSize(20);
    }

    @Test
    void oneBreakerForTheWholeClientNamedAfterItsContextId() {
        adapter.getTemplateInsightsAccess("WABA1", TENANT);

        assertThat(breakers.getCircuitBreakerRegistry().getAllCircuitBreakers())
                .extracting(CircuitBreaker::getName)
                .containsExactly("waba");
        assertThat(breaker().getCircuitBreakerConfig().getMinimumNumberOfCalls()).isEqualTo(20);
    }

    @Test
    void atMost25CallsRunAtOnceAndTheRestFailAtOnce() throws Exception {
        RESPONDER.set(exchange -> {
            sleep(1500);
            respond(exchange, 200, CREDENTIAL_JSON);
        });

        ExecutorService callers = Executors.newFixedThreadPool(30);
        try {
            List<CompletableFuture<Boolean>> calls = IntStream.range(0, 30)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> {
                        try {
                            adapter.getTemplateInsightsAccess("WABA1", TENANT);
                            return true;
                        } catch (WhatsappCredentialsNotFoundException e) {
                            return false;
                        }
                    }, callers))
                    .toList();
            long succeeded = calls.stream().map(CompletableFuture::join).filter(ok -> ok).count();

            assertThat(succeeded).isEqualTo(25);
            assertThat(RECEIVED).hasSize(25);
            // A full limit is ours, not waba's failure: the breaker stays closed.
            assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        } finally {
            callers.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- a number's WABA (template list filter)

    private static final String NUMBER_JSON = """
            {"success":true,"data":{"id":12,"organizationId":5,"projectIds":[798,800],"wabaAccountId":42,
              "displayPhoneNumber":"+91 98765 00000"}}""";
    private static final String ACCOUNT_JSON = """
            {"success":true,"data":{"id":42,"organizationId":5,"wabaId":"WABA1","status":"ACTIVE"}}""";

    private static void numberAndAccount(String number, int accountStatus, String account) {
        RESPONDER.set(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/internal/v1/waba-phone-numbers/")) {
                respond(exchange, 200, number);
            } else {
                respond(exchange, accountStatus, account);
            }
        });
    }

    @Test
    void aNumbersWabaIsTheAccountsMetaIdInTwoOrgScopedCalls() {
        numberAndAccount(NUMBER_JSON, 200, ACCOUNT_JSON);

        assertThat(numbers.wabaIdOfNumber(12L, TENANT)).isEqualTo("WABA1");

        assertThat(RECEIVED).extracting(Received::path)
                .containsExactly("/internal/v1/waba-phone-numbers/12", "/internal/v1/waba-accounts/42");
        assertThat(RECEIVED).allSatisfy(call -> {
            assertThat(call.header("X-Org-Id")).isEqualTo("5");
            assertThat(call.header("X-Internal-Api-Key")).isEqualTo("waba-key-for-this-test");
        });
    }

    @Test
    void aNumberTheProjectMayNotUseIsNotInProjectAndTheAccountIsNotAsked() {
        numberAndAccount(NUMBER_JSON.replace("[798,800]", "[800]"), 200, ACCOUNT_JSON);

        assertThatThrownBy(() -> numbers.wabaIdOfNumber(12L, TENANT))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(e -> assertThat(((ResourceNotFoundException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PHONE_NUMBER_NOT_IN_PROJECT));
        assertThat(RECEIVED).hasSize(1);
    }

    @Test
    void anotherOrganisationsNumberIsNotInProject() {
        numberAndAccount(NUMBER_JSON.replace("\"organizationId\":5", "\"organizationId\":6"), 200, ACCOUNT_JSON);

        assertThatThrownBy(() -> numbers.wabaIdOfNumber(12L, TENANT))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aNumberWabaDoesNotKnowIsNotInProject() {
        RESPONDER.set(exchange -> respond(exchange, 404, "{\"code\":\"NOT_FOUND\"}"));

        assertThatThrownBy(() -> numbers.wabaIdOfNumber(12L, TENANT))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Business number 12 is not in this project");
    }

    @Test
    void aWabaFailureIsADependencyFailureNotANotFound() {
        numberAndAccount(NUMBER_JSON, 500, "{}");

        assertThatThrownBy(() -> numbers.wabaIdOfNumber(12L, TENANT))
                .isInstanceOf(ExternalServiceException.class)
                .hasMessage("waba-service could not look up business number 12");
    }

    // ---------------------------------------------------------------- the stand-in waba-service

    private CircuitBreaker breaker() {
        return breakers.getCircuitBreakerRegistry().circuitBreaker("waba");
    }

    private static HttpServer startWaba() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            server.createContext("/", exchange -> {
                RECEIVED.add(new Received(exchange.getLocalAddress().getPort(), exchange.getRequestMethod(),
                        exchange.getRequestURI().getPath(), copy(exchange.getRequestHeaders())));
                try {
                    RESPONDER.get().respond(exchange);
                } finally {
                    exchange.close();
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String uri(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static Map<String, List<String>> copy(Headers headers) {
        return headers.entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(e -> e.getKey().toLowerCase(), Map.Entry::getValue));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    private interface Responder {
        void respond(HttpExchange exchange) throws IOException;
    }

    private record Received(int port, String method, String path, Map<String, List<String>> headers) {
        String header(String name) {
            List<String> values = headers.get(name.toLowerCase());
            return values == null || values.isEmpty() ? null : values.get(0);
        }
    }
}
