package com.apargo.services.template.infrastructure.config.properties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Thread pool sizing for media download/upload during template sync —
 * bound to {@code media-sync.*}.
 *
 * <p>These were three {@code private static final int} constants on
 * {@code MediaSyncThreadPoolConfig}. Pool sizing is the definition of an
 * environment-specific value: the right number on a developer laptop and the
 * right number on a production node are not the same, and baking it into a
 * class means the only way to change it is a rebuild and a redeploy.
 */
@Data
@Validated
@ConfigurationProperties(prefix = "media-sync")
public class MediaSyncProperties {

    /**
     * Fixed size of the download pool. This is blocking HTTP I/O against
     * Meta's CDN, so the useful ceiling is set by Meta's rate limits — not by
     * CPU count. The sync jobs themselves run on {@link #syncPoolSize}.
     */
    @Positive
    private int poolSize = 15;

    /**
     * Bounded queue depth. Bounded on purpose: an unbounded queue converts
     * back-pressure into heap growth, and the failure mode becomes an
     * out-of-memory kill instead of a slow sync.
     */
    @Positive
    private int queueCapacity = 100;

    /** Idle thread keep-alive, seconds. */
    @Positive
    private long keepAliveSeconds = 60;

    /** Grace period for in-flight tasks on shutdown, seconds. */
    @Positive
    private long awaitTerminationSeconds = 30;

    /** Thread name prefix, so a stack dump attributes threads to this pool. */
    @NotBlank
    private String threadNamePrefix = "media-sync-";

    // -- The sync jobs themselves (templateSyncExecutor) -----------------

    /**
     * How many syncs run at once. A sync holds its WABA's whole template list
     * while it runs, so this bounds the heap that syncs can use. It is a
     * separate pool from the downloads on purpose: a sync waits for its
     * downloads, and waiting on tasks queued in your own pool deadlocks it.
     */
    @Positive
    private int syncPoolSize = 4;

    /** Syncs waiting for a thread. A queued sync holds nothing but its ids; past this, a sync is refused with 503. */
    @Positive
    private int syncQueueCapacity = 50;

    @NotBlank
    private String syncThreadNamePrefix = "template-sync-";

    // -- One media download from Meta's CDN ------------------------------

    @NotNull
    private Duration downloadConnectTimeout = Duration.ofSeconds(10);

    /** Longest wait for the next bytes. Without it a stalled socket holds a thread forever. */
    @NotNull
    private Duration downloadReadTimeout = Duration.ofSeconds(30);

    /** Longest a whole download may take, however steadily the bytes arrive. */
    @NotNull
    private Duration downloadTimeout = Duration.ofMinutes(2);

    /** Largest file accepted: Meta's own cap, 100 MB for a document. */
    @Positive
    private long downloadMaxBytes = 100L * 1024 * 1024;
}
