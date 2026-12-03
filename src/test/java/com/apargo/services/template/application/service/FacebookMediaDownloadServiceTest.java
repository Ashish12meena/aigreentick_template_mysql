package com.apargo.services.template.application.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Every media download is bounded and leaves no temp file when it fails
 * (heap-memory-audit-2026-12-03, F2 and F5). Served by a local HTTP server.
 */
class FacebookMediaDownloadServiceTest {

    private static final long MAX_BYTES = 1_000;

    private final CountDownLatch release = new CountDownLatch(1);
    private HttpServer server;
    private ExecutorService handlers;
    private String base;

    private final FacebookMediaDownloadService downloads = new FacebookMediaDownloadService(new MediaDownloadLimits(
            Duration.ofSeconds(2), Duration.ofMillis(300), Duration.ofMillis(600), MAX_BYTES));

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        handlers = Executors.newCachedThreadPool();
        server.setExecutor(handlers);

        server.createContext("/ok", exchange -> {
            byte[] body = "image-bytes".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        // Headers, then nothing: the socket a plain openStream() would wait on forever.
        server.createContext("/stalled", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().flush();
            await();
            exchange.close();
        });
        server.createContext("/declared-too-large", exchange -> {
            exchange.sendResponseHeaders(200, MAX_BYTES + 1);
            await();
            exchange.close();
        });
        // Chunked, so no length is declared: the limit must hold while streaming.
        server.createContext("/streams-too-much", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(new byte[(int) MAX_BYTES * 3]);
            } catch (IOException clientHungUp) {
                // expected
            }
        });
        // Keeps every read inside the read timeout but never finishes in time.
        server.createContext("/trickle", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                for (int i = 0; i < 100 && release.getCount() > 0; i++) {
                    out.write('x');
                    out.flush();
                    Thread.sleep(50);
                }
            } catch (IOException | InterruptedException clientHungUp) {
                // expected
            }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        release.countDown();
        server.stop(0);
        handlers.shutdownNow();
    }

    @Test
    void aDownloadArrivesWhole() throws IOException {
        File file = downloads.downloadToTempFile(base + "/ok", "IMAGE");
        try {
            assertThat(file.getName()).startsWith("media_sync_").endsWith(".jpg");
            assertThat(Files.readString(file.toPath())).isEqualTo("image-bytes");
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    @Test
    void aStalledSocketFailsAfterTheReadTimeoutAndLeavesNoFile() {
        Set<String> before = tempFiles();
        long start = System.nanoTime();

        assertThatThrownBy(() -> downloads.downloadToTempFile(base + "/stalled", "VIDEO"))
                .isInstanceOf(IOException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(tempFiles()).isEqualTo(before);
    }

    @Test
    void aDownloadThatNeverFinishesFailsAfterTheTotalLimit() {
        Set<String> before = tempFiles();

        assertThatThrownBy(() -> downloads.downloadToTempFile(base + "/trickle", "DOCUMENT"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("took longer than");

        assertThat(tempFiles()).isEqualTo(before);
    }

    @Test
    void aFileOverTheLimitIsRefusedWhetherDeclaredOrStreamed() {
        Set<String> before = tempFiles();

        assertThatThrownBy(() -> downloads.downloadToTempFile(base + "/declared-too-large", "IMAGE"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("the limit is " + MAX_BYTES);
        assertThatThrownBy(() -> downloads.downloadToTempFile(base + "/streams-too-much", "IMAGE"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("larger than the limit");

        assertThat(tempFiles()).isEqualTo(before);
    }

    @Test
    void aFailedResponseLeavesNoFile() {
        Set<String> before = tempFiles();

        assertThatThrownBy(() -> downloads.downloadToTempFile(base + "/missing", "IMAGE"))
                .isInstanceOf(IOException.class);

        assertThat(tempFiles()).isEqualTo(before);
    }

    private void await() {
        try {
            release.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Set<String> tempFiles() {
        File[] files = new File(System.getProperty("java.io.tmpdir"))
                .listFiles((dir, name) -> name.startsWith("media_sync_"));
        return files == null ? Set.of() : Arrays.stream(files).map(File::getName).collect(Collectors.toSet());
    }
}
