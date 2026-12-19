package com.apargo.services.template.application.service;

import com.apargo.services.template.application.analytics.AnalyticsWindow;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalCounts;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.StatusChange;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * Template approvals across all organizations (doc 107 §4.4, P4), or the organizations of a
 * {@link ReportScope} (doc 109 §6.3).
 *
 * <p>The rules are the per-project report's, reused as they are
 * ({@link TemplateApprovalAnalyticsService#counts} and {@link TemplateApprovalAnalyticsService#reasons}):
 * submitted, approved, rejected, failed, paused, disabled and the approval rate; null before
 * {@code analytics.counting-since.template-history}. The ranking and the reasons list what was
 * recorded in the period.
 *
 * <p>Days are counted in {@code timezone} (UTC when not sent), as on the per-project report. The
 * STATUS changes of the period are read as five small columns through {@code idx_type_changed} and
 * counted here, where the day boundaries of a named zone are known: per day, per organization and
 * per reason from one read. A change without an organization (its template row is gone) counts in
 * the totals but not in the ranking.
 */
@Service
public class AdminTemplateAnalyticsService implements AdminTemplateAnalyticsUseCase {

    private static final Map<String, ToLongFunction<ApprovalCounts>> SORT_KEYS = Map.of(
            SORT_SUBMITTED, ApprovalCounts::submitted,
            "approved", ApprovalCounts::approved,
            "rejected", ApprovalCounts::rejected);

    private final AdminTemplateAnalyticsPort repository;
    private final AnalyticsProperties properties;
    private final Clock clock;

    @Autowired
    public AdminTemplateAnalyticsService(AdminTemplateAnalyticsPort repository, AnalyticsProperties properties) {
        this(repository, properties, Clock.systemUTC());
    }

    AdminTemplateAnalyticsService(AdminTemplateAnalyticsPort repository, AnalyticsProperties properties,
                                  Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public AdminApprovalReport approvals(String period, LocalDate from, LocalDate to, String timezone,
                                         ReportScope scope, Ranking ranking, String sort,
                                         boolean descending, int page, int size) {
        ToLongFunction<ApprovalCounts> sortKey = SORT_KEYS.get(sort == null ? SORT_SUBMITTED : sort);
        if (sortKey == null) {
            throw new IllegalArgumentException("sort not allowed: " + sort); // the controller checks it first
        }
        boolean byProject = ranking == Ranking.PROJECT;
        Instant now = clock.instant();
        AnalyticsWindow window = AnalyticsWindow.resolve(period, from, to, timezone, now);
        LocalDate since = properties.getCountingSince().getTemplateHistory();
        Instant periodStart = window.start(window.from());

        List<StatusChange> changes = repository.statusChanges(scope, window.start(window.previousFrom()),
                window.start(window.to().plusDays(1)));
        List<StatusChange> inPeriod = changes.stream().filter(c -> !c.changedAt().isBefore(periodStart)).toList();
        List<TemplateStatusHistory> periodRows = rows(inPeriod);
        List<TemplateStatusHistory> previousRows = rows(changes.stream()
                .filter(c -> c.changedAt().isBefore(periodStart)).toList());

        List<ApprovalCounts> series = new ArrayList<>();
        for (LocalDate d = window.from(); !d.isAfter(window.to()); d = d.plusDays(1)) {
            Instant dayStart = window.start(d);
            Instant dayEnd = window.start(d.plusDays(1));
            series.add(TemplateApprovalAnalyticsService.counts(counted(since, d), d, periodRows.stream()
                    .filter(r -> !r.getChangedAt().isBefore(dayStart) && r.getChangedAt().isBefore(dayEnd))
                    .toList()));
        }

        return new AdminApprovalReport(window.code(), window.zone().getId(), window.from(), window.to(),
                scope.organizationId(), scope.projectId(),
                TemplateApprovalAnalyticsService.counts(counted(since, window.from()), null, periodRows),
                window.previousFrom(), window.previousTo(),
                TemplateApprovalAnalyticsService.counts(counted(since, window.previousFrom()), null, previousRows),
                series, TemplateApprovalAnalyticsService.reasons(periodRows),
                byProject ? null : ranked(inPeriod, StatusChange::organizationId, sortKey, descending, page, size,
                        (id, org, c) -> new OrganizationApprovals(id, c.submitted(), c.approved(), c.rejected(),
                                c.failed(), c.paused(), c.disabled(), c.approvalRate())),
                byProject ? ranked(inPeriod, StatusChange::projectId, sortKey, descending, page, size,
                        (id, org, c) -> new ProjectApprovals(id, org, c.submitted(), c.approved(), c.rejected(),
                                c.failed(), c.paused(), c.disabled(), c.approvalRate())) : null, now);
    }

    /** Builds one ranking row from its id, the organization it belongs to and its counts. */
    private interface Row<T> {
        T of(long id, long organizationId, ApprovalCounts counts);
    }

    private record Owner(long id, long organizationId, ApprovalCounts counts) {
    }

    /** One page of the organizations or projects ({@code id}) by {@code sortKey}, then id. */
    private static <T> RankedPage<T> ranked(List<StatusChange> inPeriod, Function<StatusChange, Long> id,
                                            ToLongFunction<ApprovalCounts> sortKey, boolean descending,
                                            int page, int size, Row<T> row) {
        Map<Long, List<StatusChange>> byId = inPeriod.stream()
                .filter(c -> c.organizationId() != null)
                .collect(Collectors.groupingBy(id));
        List<Owner> all = new ArrayList<>();
        byId.forEach((key, list) -> all.add(new Owner(key, list.getFirst().organizationId(),
                TemplateApprovalAnalyticsService.counts(true, null, rows(list)))));
        Comparator<Owner> bySort = Comparator.comparingLong(o -> sortKey.applyAsLong(o.counts()));
        all.sort((descending ? bySort.reversed() : bySort).thenComparingLong(Owner::id));
        List<T> items = all.stream().skip((long) page * size).limit(size)
                .map(o -> row.of(o.id(), o.organizationId(), o.counts())).toList();
        return new RankedPage<>(items, page, size, all.size());
    }

    /** The changes as history rows, so the per-project rules read them unchanged. Never saved. */
    private static List<TemplateStatusHistory> rows(List<StatusChange> changes) {
        return changes.stream().map(c -> TemplateStatusHistory.builder()
                        .changeType(TemplateApprovalAnalyticsService.STATUS)
                        .valueBefore(c.valueBefore()).valueAfter(c.valueAfter()).reason(c.reason())
                        .changedAt(c.changedAt()).build())
                .toList();
    }

    private static boolean counted(LocalDate since, LocalDate day) {
        return since != null && !day.isBefore(since);
    }
}
