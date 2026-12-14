package com.apargo.services.template.application.service;

import com.apargo.services.template.application.analytics.AnalyticsWindow;
import com.apargo.services.template.application.port.in.TemplateHistoryUseCase;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;
import com.apargo.services.template.domain.service.TemplateQueryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * {@link TemplateHistoryUseCase} (doc 98 task 3.3): a keyset walk over {@code template_status_history}
 * on {@code (changed_at DESC, id DESC)}, so rows recorded while someone pages never shift a page.
 *
 * <p>The cursor is base64url of {@code "<changed_at in epoch microseconds>|<id>"}: the column is
 * {@code DATETIME(6)}, so microseconds name a row's place exactly.
 */
@Service
public class TemplateHistoryService implements TemplateHistoryUseCase {

    static final Set<String> FIELDS = Set.of("STATUS", "QUALITY", "CATEGORY");
    /** Open ends of the range; inside what MySQL DATETIME holds. */
    static final Instant EARLIEST = Instant.parse("1970-01-02T00:00:00Z");
    static final Instant LATEST = Instant.parse("9000-01-01T00:00:00Z");

    private final TemplateQueryService templates;
    private final TemplateStatusHistoryRepository history;
    private final Clock clock;

    @Autowired
    public TemplateHistoryService(TemplateQueryService templates, TemplateStatusHistoryRepository history) {
        this(templates, history, Clock.systemUTC());
    }

    TemplateHistoryService(TemplateQueryService templates, TemplateStatusHistoryRepository history, Clock clock) {
        this.templates = templates;
        this.history = history;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public HistoryPage history(Long templateId, Long projectId, String field, LocalDate from, LocalDate to,
                               String timezone, String cursor, int size) {
        if (size < 1 || size > MAX_SIZE) {
            throw new InvalidRequestException("size: must be 1 to %d".formatted(MAX_SIZE));
        }
        Set<String> types = types(field);
        ZoneId zone = AnalyticsWindow.zone(timezone);
        Instant lower = EARLIEST;
        Instant upper = LATEST;
        if (from != null || to != null) {
            AnalyticsWindow window = AnalyticsWindow.resolve(null, from, to, zone.getId(), clock.instant());
            lower = window.start(window.from());
            upper = window.start(window.to().plusDays(1));
        }
        Cursor after = cursor == null || cursor.isBlank() ? new Cursor(LATEST, Long.MAX_VALUE) : Cursor.decode(cursor);

        templates.getByIdAndProject(templateId, projectId); // 404 outside the project

        List<TemplateStatusHistory> rows = history.findHistoryPage(templateId, types, lower, upper,
                after.changedAt(), after.id(), PageRequest.of(0, size + 1));
        boolean more = rows.size() > size;
        List<TemplateStatusHistory> page = more ? rows.subList(0, size) : rows;
        String next = null;
        if (more) {
            TemplateStatusHistory last = page.get(page.size() - 1);
            next = new Cursor(last.getChangedAt(), last.getId()).encode();
        }
        return new HistoryPage(page.stream().map(TemplateHistoryService::entry).toList(), size, next);
    }

    private static Set<String> types(String field) {
        if (field == null || field.isBlank()) {
            return FIELDS;
        }
        String type = field.trim().toUpperCase(Locale.ROOT);
        if (!FIELDS.contains(type)) {
            throw new InvalidRequestException(
                    "field: '%s' is not a history field; must be STATUS, QUALITY or CATEGORY".formatted(field));
        }
        return Set.of(type);
    }

    private static HistoryEntry entry(TemplateStatusHistory h) {
        return new HistoryEntry(h.getId(), h.getChangedAt(), h.getChangeType(), h.getValueBefore(),
                h.getValueAfter(), h.getReason());
    }

    /** A place in the walk: the last row of the page before. */
    record Cursor(Instant changedAt, long id) {

        String encode() {
            long micros = ChronoUnit.MICROS.between(Instant.EPOCH, changedAt);
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((micros + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String cursor) {
            try {
                String text = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
                int bar = text.indexOf('|');
                long micros = Long.parseLong(text.substring(0, bar));
                long id = Long.parseLong(text.substring(bar + 1));
                Instant at = Instant.EPOCH.plus(micros, ChronoUnit.MICROS);
                if (id <= 0 || at.isBefore(EARLIEST) || at.isAfter(LATEST)) {
                    throw new IllegalArgumentException();
                }
                return new Cursor(at, id);
            } catch (RuntimeException e) {
                throw new InvalidRequestException(
                        "cursor: not a cursor from this list; send nextCursor exactly as returned, or leave it out");
            }
        }
    }
}
