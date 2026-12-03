package com.apargo.services.template.application.service;



import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.security.SecureRandom;

import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Handles downloading media files from Facebook URLs to local temp files.
 * Pure application logic — no HTTP client dependencies, no Spring WebClient.
 * Uses standard Java URL I/O which is sufficient for downloading from
 * Facebook's CDN handles.
 *
 * Kept separate from MediaSyncService so the download concern can be
 * tested and reasoned about independently.
 *
 * <p><b>Every download is bounded</b> (heap-memory-audit-2026-12-03, F2):
 * connect and read timeouts, a total time limit and a size limit, all from
 * {@code media-sync.download-*}. {@code URL.openStream()} has no timeout at
 * all, so one stalled CDN socket used to hold a pool thread, and the sync
 * waiting for it, until a restart. A download that fails leaves no temp file.
 */
@Service
@Slf4j
public class FacebookMediaDownloadService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int BUFFER_BYTES = 16 * 1024;

    private final MediaDownloadLimits limits;

    public FacebookMediaDownloadService(MediaDownloadLimits limits) {
        this.limits = limits;
    }

    /**
     * Downloads a Facebook media handle URL to a local temp file.
     *
     * @param sourceUrl Facebook media handle URL
     * @param mediaType IMAGE, VIDEO, or DOCUMENT — determines file extension
     * @return temp file on disk, caller is responsible for deletion
     * @throws IOException if download fails, is too large or too slow; no file is left behind
     */
    public File downloadToTempFile(String sourceUrl, String mediaType) throws IOException {
        String ext = resolveExtension(mediaType);
        String prefix = "media_sync_" + randomHex(8) + "_";
        File tempFile = File.createTempFile(prefix, ext);

        log.debug("Downloading media. url={} dest={}", sourceUrl, tempFile.getAbsolutePath());

        try {
            copy(sourceUrl, tempFile);
        } catch (IOException | RuntimeException e) {
            if (!tempFile.delete()) {
                log.warn("Failed to delete temp file after a failed download: {}", tempFile.getAbsolutePath());
            }
            throw e;
        }

        log.debug("Download complete. bytes={} file={}", tempFile.length(), tempFile.getName());
        return tempFile;
    }

    @SuppressWarnings("deprecation") // new URL(String): same parsing as the openStream() this replaced
    private void copy(String sourceUrl, File target) throws IOException {
        long maxBytes = limits.maxBytes();
        long deadline = System.nanoTime() + limits.totalTimeout().toNanos();

        URLConnection connection = new URL(sourceUrl).openConnection();
        connection.setConnectTimeout(millis(limits.connectTimeout().toMillis()));
        connection.setReadTimeout(millis(limits.readTimeout().toMillis()));

        boolean complete = false;
        try (InputStream in = connection.getInputStream();
             OutputStream out = Files.newOutputStream(target.toPath())) {

            long declared = connection.getContentLengthLong();
            if (declared > maxBytes) {
                throw new IOException("Media is " + declared + " bytes; the limit is " + maxBytes);
            }

            byte[] buffer = new byte[BUFFER_BYTES];
            long total = 0;
            int read;
            // Each read() waits at most the read timeout, so checking the deadline
            // between reads bounds the whole download.
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Media is larger than the limit of " + maxBytes + " bytes");
                }
                if (System.nanoTime() - deadline > 0) {
                    throw new IOException("Media download took longer than " + limits.totalTimeout());
                }
                out.write(buffer, 0, read);
            }
            complete = true;
        } finally {
            // An abandoned response must not go back to the keep-alive cache half read.
            if (!complete && connection instanceof HttpURLConnection http) {
                http.disconnect();
            }
        }
    }

    private static int millis(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1, value));
    }

    private String resolveExtension(String mediaType) {
        if (mediaType == null) return ".bin";
        return switch (mediaType.toUpperCase()) {
            case "VIDEO"    -> ".mp4";
            case "DOCUMENT" -> ".pdf";
            case "IMAGE"    -> ".jpg";
            default         -> ".bin";
        };
    }

    private String randomHex(int bytes) {
        byte[] buf = new byte[bytes];
        SECURE_RANDOM.nextBytes(buf);
        StringBuilder sb = new StringBuilder(buf.length * 2);
        for (byte b : buf) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
