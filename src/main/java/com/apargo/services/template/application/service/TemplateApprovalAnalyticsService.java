package com.apargo.services.template.application.service;

import com.apargo.services.template.application.analytics.AnalyticsWindow;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;
import com.apargo.services.template.domain.repository.WhatsappTemplateQueryRepository;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Template approvals over a period (doc 98 task 2.5), from {@code template_status_history} (step
 * T1) read by {@code idx_project_changed}, with template names by primary key.
 *
 * <h2>Reading the history (doc 98 §1.2)</h2>
 * <ul>
 *   <li>Submitted: a STATUS row to SUBMITTED, or to PENDING from APPROVED, REJECTED or PAUSED (an
 *       edit sent back to Meta for review).</li>
 *   <li>Approved, rejected, paused, disabled: a STATUS row to that value.</li>
 *   <li>Failed: a STATUS row to FAILED: Meta refused the request itself, not a review rejection,
 *       so it is not in the approval rate.</li>
 * </ul>
 * A row counts on the day it was recorded, in {@code timezone}.
 *
 * <h2>No data is null</h2>
 * Before {@code analytics.counting-since.template-history} nothing was recorded: those days are
 * null, and totals or the comparison are null when their stretch starts before it. Reasons and
 * changes list what was recorded in the period.
 */
@Service
public class TemplateApprovalAnalyticsService implements TemplateApprovalAnalyticsUseCase {

    static final String STATUS = "STATUS";
    static final String QUALITY = "QUALITY";
    static final String CATEGORY = "CATEGORY";
    static final String NO_REASON = "No reason given";
    static final int TOP_REASONS = 10;
    private static final Set<String> BACK_TO_REVIEW_FROM = Set.of("APPROVED", "REJECTED", "PAUSED");

    private final TemplateStatusHistoryRepository history;
    private final WhatsappTemplateQueryRepository templates;
    private final AnalyticsProperties properties;
    private final Clock clock;

    @Autowired
    public TemplateApprovalAnalyticsService(TemplateStatusHistoryRepository history,
                                            WhatsappTemplateQueryRepository templates,
                                            AnalyticsProperties properties) {
        this(history, templates, properties, Clock.systemUTC());
    }

    TemplateApprovalAnalyticsService(TemplateStatusHistoryRepository history, WhatsappTemplateQueryRepository templates,
                                     AnalyticsProperties properties, Clock clock) {
        this.history = history;
        this.templates = templates;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ApprovalReport approvals(Long projectId, String period, LocalDate from, LocalDate to, String timezone) {
        Instant now = clock.instant();
        AnalyticsWindow window = AnalyticsWindow.resolve(period, from, to, timezone, now);
        LocalDate since = properties.getCountingSince().getTemplateHistory();
        Instant periodStart = window.start(window.from());

        List<TemplateStatusHistory> rows = history
                .findByProjectIdAndChangedAtGreaterThanEqualAndChangedAtLessThanOrderByChangedAtAscIdAsc(
                        projectId, window.start(window.previousFrom()), window.start(window.to().plusDays(1)));
        List<TemplateStatusHistory> inPeriod = rows.stream()
                .filter(r -> !r.getChangedAt().isBefore(periodStart)).toList();
        List<TemplateStatusHistory> inPrevious = rows.stream()
                .filter(r -> r.getChangedAt().isBefore(periodStart)).toList();

        List<ApprovalCounts> series = new ArrayList<>();
        for (LocalDate d = window.from(); !d.isAfter(window.to()); d = d.plusDays(1)) {
            Instant dayStart = window.start(d);
            Instant dayEnd = window.start(d.plusDays(1));
            series.add(counts(counted(since, d), d, inPeriod.stream()
                    .filter(r -> !r.getChangedAt().isBefore(dayStart) && r.getChangedAt().isBefore(dayEnd))
                    .toList()));
        }

        Map<Long, WhatsappTemplate> names = templates.findAllById(inPeriod.stream()
                        .filter(r -> QUALITY.equals(r.getChangeType()) || CATEGORY.equals(r.getChangeType()))
                        .map(TemplateStatusHistory::getTemplateId).distinct().toList())
                .stream().collect(Collectors.toMap(WhatsappTemplate::getId, Function.identity()));

        return new ApprovalReport(window.code(), window.zone().getId(), window.from(), window.to(), since,
                counts(counted(since, window.from()), null, inPeriod),
                window.previousFrom(), window.previousTo(),
                counts(counted(since, window.previousFrom()), null, inPrevious),
                series, reasons(inPeriod),
                changes(inPeriod, QUALITY, names), changes(inPeriod, CATEGORY, names), now);
    }

    static ApprovalCounts counts(boolean counted, LocalDate date, List<TemplateStatusHistory> rows) {
        if (!counted) {
            return new ApprovalCounts(date, null, null, null, null, null, null, null);
        }
        long submitted = 0;
        Map<String, Long> to = new HashMap<>();
        for (TemplateStatusHistory row : rows) {
            if (!STATUS.equals(row.getChangeType()) || row.getValueAfter() == null) {
                continue;
            }
            if (isSubmission(row)) {
                submitted++;
            }
            to.merge(row.getValueAfter(), 1L, Long::sum);
        }
        long approved = to.getOrDefault("APPROVED", 0L);
        long rejected = to.getOrDefault("REJECTED", 0L);
        return new ApprovalCounts(date, submitted, approved, rejected, to.getOrDefault("FAILED", 0L),
                to.getOrDefault("PAUSED", 0L), to.getOrDefault("DISABLED", 0L), rate(approved, approved + rejected));
    }

    /** To SUBMITTED, or back to PENDING from a decided status (an edit sent for review). */
    static boolean isSubmission(TemplateStatusHistory row) {
        return "SUBMITTED".equals(row.getValueAfter())
                || ("PENDING".equals(row.getValueAfter()) && row.getValueBefore() != null
                && BACK_TO_REVIEW_FROM.contains(row.getValueBefore()));
    }

    /** Meta's rejection reasons, most frequent first, at most {@value #TOP_REASONS}. */
    /** By reason without the detail, which Meta writes for one template: with it, no two would count together. */
    static List<ReasonCount> reasons(List<TemplateStatusHistory> rows) {
        Map<String, Long> byReason = new LinkedHashMap<>();
        rows.stream()
                .filter(r -> STATUS.equals(r.getChangeType()) && "REJECTED".equals(r.getValueAfter()))
                .forEach(r -> byReason.merge(RejectionReason.of(r.getReason()).reason(), 1L, Long::sum));
        return byReason.entrySet().stream()
                .map(e -> new ReasonCount(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(ReasonCount::count).reversed().thenComparing(ReasonCount::reason))
                .limit(TOP_REASONS)
                .toList();
    }

    private static List<TemplateChange> changes(List<TemplateStatusHistory> rows, String type,
                                                Map<Long, WhatsappTemplate> names) {
        return rows.stream()
                .filter(r -> type.equals(r.getChangeType()))
                .map(r -> {
                    WhatsappTemplate template = names.get(r.getTemplateId());
                    return new TemplateChange(r.getChangedAt(), r.getTemplateId(),
                            template == null ? null : template.getName(),
                            template == null ? null : template.getLanguage(),
                            type, r.getValueBefore(), r.getValueAfter());
                })
                .toList();
    }

    private static Double rate(long part, long whole) {
        if (whole <= 0) {
            return null;
        }
        return BigDecimal.valueOf(part * 100.0 / whole).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static boolean counted(LocalDate since, LocalDate day) {
        return since != null && !day.isBefore(since);
    }
}
