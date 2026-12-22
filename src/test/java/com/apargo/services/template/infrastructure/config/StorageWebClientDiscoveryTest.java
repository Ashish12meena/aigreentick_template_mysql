package com.apargo.services.template.infrastructure.config;

import com.apargo.services.template.infrastructure.config.properties.FacebookClientProperties;
import com.apargo.services.template.infrastructure.config.properties.InternalApiProperties;
import com.apargo.services.template.infrastructure.config.properties.MediaServiceProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The storage-service WebClient finds storage by its service name, {@code http://storage-service},
 * through the load balancer, and still sends this service's internal credentials. The copy is
 * registered with Spring Cloud's simple discovery client instead of Eureka; the load balancer reads
 * either the same way.
 */
@SpringBootTest(
        classes = StorageWebClientDiscoveryTest.WebClientsOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.profiles.active=feign-test",
                "eureka.client.enabled=false",
                "media-service.api-key=storage-key-for-this-test",
        })
class StorageWebClientDiscoveryTest {

    private static final Map<String, String> RECEIVED = new ConcurrentHashMap<>();
    private static final HttpServer STORAGE = startStorage();

    @Autowired
    @Qualifier(WebClientConfig.MEDIA_WEB_CLIENT)
    private WebClient storage;

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            JpaRepositoriesAutoConfiguration.class,
            KafkaAutoConfiguration.class,
    })
    @EnableConfigurationProperties({MediaServiceProperties.class, FacebookClientProperties.class,
            InternalApiProperties.class})
    @Import(WebClientConfig.class)
    static class WebClientsOnly {
    }

    @DynamicPropertySource
    static void storageCopy(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.storage-service[0].uri",
                () -> "http://127.0.0.1:" + STORAGE.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        STORAGE.stop(0);
    }

    @Test
    void reachesStorageByServiceNameWithInternalCredentials() {
        String body = storage.get().uri("/api/v1/media/ping").retrieve()
                .bodyToMono(String.class).block(Duration.ofSeconds(10));

        assertThat(body).isEqualTo("pong");
        assertThat(RECEIVED).containsEntry("path", "/api/v1/media/ping")
                .containsEntry("key", "storage-key-for-this-test")
                .containsEntry("caller", "template-service");
    }

    private static HttpServer startStorage() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                RECEIVED.put("path", exchange.getRequestURI().getPath());
                RECEIVED.put("key", String.valueOf(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key")));
                RECEIVED.put("caller", String.valueOf(exchange.getRequestHeaders().getFirst("X-Internal-Caller")));
                byte[] bytes = "pong".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
