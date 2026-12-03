package com.apargo.services.template.application.service;

import java.time.Duration;

/**
 * Bounds on one media download from Meta's CDN. Built from {@code media-sync.download-*}
 * by {@code MediaSyncThreadPoolConfig}, so the application layer reads no infrastructure class.
 *
 * @param connectTimeout longest wait to connect
 * @param readTimeout    longest wait for the next bytes
 * @param totalTimeout   longest the whole download may take
 * @param maxBytes       largest file accepted
 */
public record MediaDownloadLimits(Duration connectTimeout, Duration readTimeout, Duration totalTimeout, long maxBytes) {
}
