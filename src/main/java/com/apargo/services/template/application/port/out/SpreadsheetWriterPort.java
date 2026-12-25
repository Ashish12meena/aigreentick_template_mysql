package com.apargo.services.template.application.port.out;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Writes a table as a downloadable file, streamed as rows arrive (as messaging's doc 93 writer).
 *
 * <p>Cells are typed so each format can do the right thing: a {@link String} is text, a
 * {@link Number} a number, a {@link LocalDateTime} a date-time (already in the zone the reader
 * wants), {@code null} an empty cell. In CSV they all become text; in XLSX numbers and dates stay
 * numbers and dates, so Excel can sort and sum them.
 */
public interface SpreadsheetWriterPort {

    /**
     * Starts a file with its header row. Nothing is flushed to {@code out} until rows are written
     * (CSV) or the sheet is closed (XLSX). Closing the returned sheet finishes the file; it does not
     * close {@code out}.
     */
    Sheet open(Format format, OutputStream out, String sheetName, List<String> headers) throws IOException;

    interface Sheet extends Closeable {

        void row(List<?> cells) throws IOException;
    }

    enum Format {
        CSV("csv", "text/csv;charset=UTF-8"),
        XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

        private final String extension;
        private final String contentType;

        Format(String extension, String contentType) {
            this.extension = extension;
            this.contentType = contentType;
        }

        public String extension() {
            return extension;
        }

        public String contentType() {
            return contentType;
        }

        /** Case-insensitive; {@code null} or blank is CSV. Empty when the value is no format. */
        public static Optional<Format> parse(String value) {
            if (value == null || value.isBlank()) {
                return Optional.of(CSV);
            }
            String v = value.trim().toUpperCase(Locale.ROOT);
            if ("EXCEL".equals(v)) {
                return Optional.of(XLSX);
            }
            for (Format f : values()) {
                if (f.name().equals(v)) {
                    return Optional.of(f);
                }
            }
            return Optional.empty();
        }
    }
}
