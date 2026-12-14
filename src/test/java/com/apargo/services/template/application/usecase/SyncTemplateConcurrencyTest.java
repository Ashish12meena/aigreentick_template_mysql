package com.apargo.services.template.application.usecase;

import com.apargo.services.template.application.audit.TemplateAuditEvents;
import com.apargo.services.template.application.mapper.TemplateSyncMapper;
import com.apargo.services.template.application.port.out.FacebookTemplateSyncPort;
import com.apargo.services.template.application.port.out.WabaCredentialPort;
import com.apargo.services.template.application.service.MediaSyncService;
import com.apargo.services.template.application.service.TemplateMediaCopyService;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.TemplateSyncBusyException;
import com.apargo.services.template.domain.service.TemplateCommandService;
import com.apargo.services.template.domain.service.TemplateHistoryRecorder;
import com.apargo.services.template.domain.service.TemplateQueryService;
import com.apargo.services.template.infrastructure.config.MediaSyncThreadPoolConfig;
import com.apargo.services.template.infrastructure.config.properties.MediaSyncProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * How many syncs run, and where (heap-memory-audit-2026-12-03, F1 and F3).
 */
class SyncTemplateConcurrencyTest {

    private final List<Runnable> submitted = new ArrayList<>();
    private boolean full;
    private final Executor syncPool = task -> {
        if (full) {
            throw new TaskRejectedException("full");
        }
        submitted.add(task);
    };
    private final TemplateAuditEvents audit = mock(TemplateAuditEvents.class);

    private final SyncTemplateFromFacebookUseCaseImpl sync = new SyncTemplateFromFacebookUseCaseImpl(
            mock(WabaCredentialPort.class), mock(FacebookTemplateSyncPort.class),
            mock(TemplateQueryService.class), mock(TemplateCommandService.class),
            mock(TemplateSyncMapper.class), mock(MediaSyncService.class), syncPool, audit,
            mock(TemplateHistoryRecorder.class), mock(TemplateMediaCopyService.class));

    @Test
    void aSecondSyncOfTheSameWabaJoinsTheFirstInsteadOfRunningAgain() {
        assertThat(sync.execute(1L, 9L, "waba-1").isStarted()).isTrue();
        assertThat(sync.execute(1L, 9L, "waba-1").isStarted()).isTrue();
        sync.execute(1L, 9L, "waba-2");
        sync.execute(2L, 9L, "waba-1");

        assertThat(submitted).hasSize(3);
    }

    @Test
    void aWabaCanBeSyncedAgainOnceItsSyncHasEndedHoweverItEnded() {
        sync.execute(1L, 9L, "waba-1");
        // The mocked credentials port returns null, so this sync fails; it must still let go.
        submitted.get(0).run();
        verify(audit).templateSyncFailed(eq(9L), eq(1L), eq("waba-1"), any());

        sync.execute(1L, 9L, "waba-1");

        assertThat(submitted).hasSize(2);
    }

    @Test
    void aSyncThatCannotBeQueuedIsRefusedAndLeavesNoTrace() {
        full = true;
        assertThatThrownBy(() -> sync.execute(1L, 9L, "waba-1"))
                .isInstanceOf(TemplateSyncBusyException.class)
                .satisfies(e -> assertThat(((TemplateSyncBusyException) e).getErrorCode())
                        .isEqualTo(ErrorCode.TEMPLATE_SYNC_BUSY));

        full = false;
        sync.execute(1L, 9L, "waba-1");

        assertThat(submitted).hasSize(1);
    }

    /**
     * Every sync thread busy, each waiting for downloads: the downloads run on their own pool,
     * so every sync finishes. When both ran on one pool this waited forever.
     */
    @Test
    void syncsWaitingForTheirDownloadsAlwaysFinish() throws Exception {
        MediaSyncProperties properties = new MediaSyncProperties();
        properties.setPoolSize(2);
        properties.setQueueCapacity(10);
        properties.setSyncPoolSize(2);
        properties.setSyncQueueCapacity(1);
        MediaSyncThreadPoolConfig config = new MediaSyncThreadPoolConfig(properties);
        ThreadPoolTaskExecutor syncs = config.templateSyncExecutor();
        ThreadPoolTaskExecutor downloads = config.mediaSyncExecutor();
        try {
            CountDownLatch finished = new CountDownLatch(2);
            for (int s = 0; s < 2; s++) {
                syncs.execute(() -> {
                    List<CompletableFuture<Void>> files = new ArrayList<>();
                    for (int d = 0; d < 3; d++) {
                        files.add(CompletableFuture.runAsync(() -> { }, downloads));
                    }
                    CompletableFuture.allOf(files.toArray(new CompletableFuture[0])).join();
                    finished.countDown();
                });
            }
            assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            syncs.shutdown();
            downloads.shutdown();
        }
    }

    /** A full sync pool refuses; it never runs a sync on the caller's (request) thread. */
    @Test
    void aFullSyncPoolRefusesInsteadOfRunningOnTheCaller() {
        MediaSyncProperties properties = new MediaSyncProperties();
        properties.setSyncPoolSize(2);
        properties.setSyncQueueCapacity(1);
        ThreadPoolTaskExecutor syncs = new MediaSyncThreadPoolConfig(properties).templateSyncExecutor();
        CountDownLatch hold = new CountDownLatch(1);
        try {
            for (int i = 0; i < 3; i++) {
                syncs.execute(() -> {
                    try {
                        hold.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            Thread caller = Thread.currentThread();
            assertThatThrownBy(() -> syncs.execute(() -> assertThat(Thread.currentThread()).isNotSameAs(caller)))
                    .isInstanceOf(TaskRejectedException.class);
        } finally {
            hold.countDown();
            syncs.shutdown();
        }
    }
}
