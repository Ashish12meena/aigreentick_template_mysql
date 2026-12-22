package com.apargo.services.template.infrastructure.client.account;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.common.exception.WhatsappCredentialsNotFoundException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A copy of waba-service that has stopped but is still listed, as happens for a while after a crash
 * (doc 106 section F, "What Eureka does not do").
 *
 * <p>The call that lands on it fails, and is not quietly retried on the other copy: load-balancer
 * retries are off ({@code spring.cloud.loadbalancer.retry.enabled: false}, trap 4), although
 * spring-retry is on this service's classpath. The failure is the normal "credentials unavailable"
 * one, and the next call reaches the working copy.
 */
@SpringBootTest(
        classes = WabaClientFeignTest.FeignOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.profiles.active=feign-test",
                "eureka.client.enabled=false",
        })
class WabaClientStoppedCopyTest {

    private static final TenantScope TENANT = new TenantScope(5L, 798L);
    private static final AtomicInteger RECEIVED = new AtomicInteger();
    private static final HttpServer WORKING = startWorkingCopy();
    private static final int STOPPED_PORT = stoppedPort();

    @Autowired
    private WabaCredentialAdapter adapter;

    @MockitoBean
    private TemplateRoutePolicy routePolicy;

    @DynamicPropertySource
    static void wabaCopies(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.waba-service[0].uri",
                () -> WabaClientFeignTest.uri(WORKING));
        registry.add("spring.cloud.discovery.client.simple.instances.waba-service[1].uri",
                () -> "http://127.0.0.1:" + STOPPED_PORT);
    }

    @AfterAll
    static void stop() {
        WORKING.stop(0);
    }

    @Test
    void theCallToTheStoppedCopyFailsOnceAndIsNotResentToTheOther() {
        List<String> outcomes = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            try {
                outcomes.add(adapter.getTemplateInsightsAccess("WABA1", TENANT).accessToken());
            } catch (WhatsappCredentialsNotFoundException e) {
                outcomes.add(e.getMessage());
            }
        }

        // Round robin: one call per copy. With load-balancer retries on, both would succeed.
        assertThat(outcomes).containsExactlyInAnyOrder(
                "token-1", "Unexpected error resolving WABA credentials for wabaId=WABA1");
        assertThat(RECEIVED).hasValue(1);
    }

    private static HttpServer startWorkingCopy() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                RECEIVED.incrementAndGet();
                byte[] body = "{\"success\":true,\"data\":{\"wabaAccountId\":42,\"accessToken\":\"token-1\"}}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A port that was just in use and now has nothing listening on it. */
    private static int stoppedPort() {
        try (ServerSocket socket = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
