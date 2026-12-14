package com.apargo.services.template.application.port.in;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One template's change history, newest first, a page at a time (doc 98 task 3.3): every status,
 * quality rating and category change recorded in {@code template_status_history}.
 */
public interface TemplateHistoryUseCase {

    int DEFAULT_SIZE = 50;
    int MAX_SIZE = 100;

    /**
     * @param field    STATUS, QUALITY or CATEGORY; all three when null
     * @param from     first day (inclusive) in {@code timezone}; with {@code to}, at most 92 days
     * @param timezone IANA zone the days are cut in; UTC when blank
     * @param cursor   {@code nextCursor} of the page before; null for the first page
     * @throws com.apargo.services.template.common.exception.ResourceNotFoundException when the template is
     *         not in the project (404 TEMPLATE_NOT_FOUND)
     */
    HistoryPage history(Long templateId, Long projectId, String field, LocalDate from, LocalDate to,
                        String timezone, String cursor, int size);

    /**
     * @param field       STATUS, QUALITY or CATEGORY
     * @param valueBefore null for a template's first status
     * @param reason      Meta's reason, when it gave one
     */
    record HistoryEntry(long id, Instant changedAt, String field, String valueBefore, String valueAfter,
                        String reason) {
    }

    /** @param nextCursor null on the last page */
    record HistoryPage(List<HistoryEntry> items, int size, String nextCursor) {
    }
}
