package com.apargo.services.template.infrastructure.config;

import com.apargo.services.template.application.service.MediaDownloadLimits;
import com.apargo.services.template.common.logging.MdcTaskDecorator;
import com.apargo.services.template.infrastructure.config.properties.MediaSyncProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Dedicated thread pool for media download/upload during template sync.
 *
 * <h2>Why a separate pool</h2>
 *
 * <ul>
 *   <li>Isolates blocking HTTP I/O against Meta from servlet request threads
 *       and from Reactor's {@code boundedElastic} scheduler. A slow Meta
 *       response should delay a sync, not stall unrelated requests.</li>
 *   <li>Fixed size gives predictable concurrency against Meta's rate
 *       limits.</li>
 *   <li>Named threads make a stack dump during a slow sync legible.</li>
 * </ul>
 *
 * <h2>What changed</h2>
 *
 * The pool was a raw {@link ThreadPoolExecutor} with three hardcoded
 * constants, registered with {@code destroyMethod = "shutdown"}.
 * {@code shutdown()} returns immediately without waiting, so a redeploy
 * could tear the JVM down with half-uploaded media still in flight —
 * leaving templates pointing at URLs that were never written.
 *
 * <p>{@link ThreadPoolTaskExecutor} is Spring's own wrapper: it participates
 * in the context lifecycle and, with
 * {@code setWaitForTasksToCompleteOnShutdown(true)}, drains in-flight tasks
 * up to a bounded grace period. Sizing now comes from
 * {@link MediaSyncProperties}.
 *
 * <p>{@link ThreadPoolExecutor.CallerRunsPolicy} is retained deliberately.
 * When the bounded queue is full the submitting thread runs the task itself,
 * which throttles the producer instead of discarding work — for a sync,
 * slower is correct and silently dropping media is not.
 *
 * <h2>Two pools, not one</h2>
 *
 * The sync job itself runs on {@code templateSyncExecutor}; only its downloads
 * run here. Both used to run on this pool, and a sync blocks until its
 * downloads finish: with every thread held by a sync waiting on downloads
 * queued behind it, nothing could run and the pool stayed stuck until a
 * restart, keeping each sync's data in memory (heap-memory-audit-2026-12-03,
 * F1). A sync is refused with 503 rather than run on the caller when its pool
 * is full, because a sync takes minutes and the caller is a request thread.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class MediaSyncThreadPoolConfig {

    /** Bean name referenced by {@code @Qualifier} at the injection sites. */
    public static final String MEDIA_SYNC_EXECUTOR = "mediaSyncExecutor";

    /** Bean name of the pool that runs the sync jobs. */
    public static final String TEMPLATE_SYNC_EXECUTOR = "templateSyncExecutor";

    private final MediaSyncProperties properties;

    @Bean(name = MEDIA_SYNC_EXECUTOR)
    public ThreadPoolTaskExecutor mediaSyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getPoolSize());
        executor.setMaxPoolSize(properties.getPoolSize());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setKeepAliveSeconds((int) properties.getKeepAliveSeconds());
        executor.setThreadNamePrefix(properties.getThreadNamePrefix());
        executor.setAllowCoreThreadTimeOut(true);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        // Keeps X-Request-Id and tenancy in logs and outbound calls made by sync work.
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds((int) properties.getAwaitTerminationSeconds());
        executor.initialize();

        log.info("Media sync thread pool initialised: poolSize={} queueCapacity={} awaitTerminationSeconds={}",
                properties.getPoolSize(), properties.getQueueCapacity(),
                properties.getAwaitTerminationSeconds());

        return executor;
    }

    @Bean
    public MediaDownloadLimits mediaDownloadLimits() {
        return new MediaDownloadLimits(
                properties.getDownloadConnectTimeout(),
                properties.getDownloadReadTimeout(),
                properties.getDownloadTimeout(),
                properties.getDownloadMaxBytes());
    }

    @Bean(name = TEMPLATE_SYNC_EXECUTOR)
    public ThreadPoolTaskExecutor templateSyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getSyncPoolSize());
        executor.setMaxPoolSize(properties.getSyncPoolSize());
        executor.setQueueCapacity(properties.getSyncQueueCapacity());
        executor.setKeepAliveSeconds((int) properties.getKeepAliveSeconds());
        executor.setThreadNamePrefix(properties.getSyncThreadNamePrefix());
        executor.setAllowCoreThreadTimeOut(true);
        // A full pool throws TaskRejectedException (the default policy): never run a sync on the caller.
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setTaskDecorator(new MdcTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds((int) properties.getAwaitTerminationSeconds());
        executor.initialize();

        log.info("Template sync thread pool initialised: poolSize={} queueCapacity={}",
                properties.getSyncPoolSize(), properties.getSyncQueueCapacity());

        return executor;
    }
}
