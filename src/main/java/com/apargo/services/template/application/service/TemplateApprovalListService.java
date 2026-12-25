package com.apargo.services.template.application.service;

import com.apargo.services.template.application.analytics.AnalyticsWindow;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.AdminApprovalReport;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ApprovalFilter;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.Rejection;
import com.apargo.services.template.application.port.out.SpreadsheetWriterPort;
import com.apargo.services.template.application.port.out.SpreadsheetWriterPort.Format;
import com.apargo.services.template.common.exception.InvalidRequestException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Filters and sorts in memory, as the report does: the period is at most 92 days and rejections are few. */
@Slf4j
@Service
public class TemplateApprovalListService implements TemplateApprovalListUseCase {

    private static final String REJECTED_AT = "rejectedAt";

    private final AdminTemplateAnalyticsPort repository;
    private final AdminTemplateAnalyticsUseCase report;
    private final SpreadsheetWriterPort files;
    private final Clock clock;

    @Autowired
    public TemplateApprovalListService(AdminTemplateAnalyticsPort repository, AdminTemplateAnalyticsUseCase report,
                                       SpreadsheetWriterPort files) {
        this(repository, report, files, Clock.systemUTC());
    }

    TemplateApprovalListService(AdminTemplateAnalyticsPort repository, AdminTemplateAnalyticsUseCase report,
                                SpreadsheetWriterPort files, Clock clock) {
        this.repository = repository;
        this.report = report;
        this.files = files;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public RejectionPage rejections(RejectionQuery query, int page, int size) {
        List<RejectedTemplate> all = find(query, window(query));
        return new RejectionPage(all.stream().skip((long) page * size).limit(size).toList(), page, size, all.size());
    }

    @Override
    @Transactional(readOnly = true)
    public ReportFile exportRejections(RejectionQuery query, String format) {
        Format type = format(format);
        AnalyticsWindow window = window(query);
        List<RejectedTemplate> all = find(query, window);
        logged("rejections", type, query.scope(), all.size());
        return file("template-rejections", window.from(), window.to(), type, out ->
                write(out, type, "Rejections", rejectionHeaders(window.zone()), all,
                        r -> rejectionCells(r, window.zone())));
    }

    @Override
    @Transactional(readOnly = true)
    public ReportFile exportApprovals(String period, LocalDate from, LocalDate to, String timezone,
                                      ReportScope scope, Ranking ranking, String sort, boolean descending,
                                      ApprovalFilter filter, String format) {
        Format type = format(format);
        AdminApprovalReport r = report.approvals(period, from, to, timezone, scope, ranking, sort, descending, 0,
                Integer.MAX_VALUE, filter);
        boolean byProject = ranking == Ranking.PROJECT;
        List<List<Object>> rows = byProject
                ? r.byProject().items().stream().map(p -> Arrays.<Object>asList(p.organizationId(), p.projectId(),
                        p.submitted(), p.approved(), p.rejected(), p.failed(), p.paused(), p.disabled(),
                        p.approvalRate())).toList()
                : r.byOrganization().items().stream().map(o -> Arrays.<Object>asList(o.organizationId(),
                        o.submitted(), o.approved(), o.rejected(), o.failed(), o.paused(), o.disabled(),
                        o.approvalRate())).toList();
        logged("approvals", type, scope, rows.size());
        return file("template-approvals-by-" + ranking.name().toLowerCase(Locale.ROOT), r.from(), r.to(), type,
                out -> write(out, type, "Template approvals", approvalHeaders(byProject), rows, Function.identity()));
    }

    // ── rejections ──────────────────────────────────────────────────────────

    private AnalyticsWindow window(RejectionQuery q) {
        return AnalyticsWindow.resolve(q.period(), q.from(), q.to(), q.timezone(), clock.instant());
    }

    private List<RejectedTemplate> find(RejectionQuery q, AnalyticsWindow window) {
        Comparator<RejectedTemplate> order = order(q.sort(), q.descending());
        String reason = q.reason() == null ? "" : q.reason().trim();
        String text = q.search() == null ? "" : q.search().trim().toLowerCase(Locale.ROOT);
        Set<String> categories = q.categories() == null ? Set.of()
                : q.categories().stream().map(Enum::name).collect(Collectors.toSet());

        return repository.rejections(q.scope(), window.start(window.from()), window.start(window.to().plusDays(1)))
                .stream()
                .map(TemplateApprovalListService::rejected)
                .filter(r -> reason.isEmpty() || reason.equals(r.reason()))
                .filter(r -> categories.isEmpty() || categories.contains(r.category()))
                .filter(r -> text.isEmpty() || r.templateName() != null
                        && r.templateName().toLowerCase(Locale.ROOT).contains(text))
                .sorted(order) // stable: equal rows stay newest first
                .toList();
    }

    private static RejectedTemplate rejected(Rejection r) {
        RejectionReason reason = RejectionReason.of(r.reason());
        return new RejectedTemplate(r.templateId(), r.templateName(), r.category(), r.language(), r.organizationId(),
                r.projectId(), reason.reason(), reason.detail(), r.submittedAt(), r.rejectedAt());
    }

    /** A missing value is last in either order. */
    private static Comparator<RejectedTemplate> order(String sort, boolean descending) {
        return switch (sort == null || sort.isBlank() ? REJECTED_AT : sort.trim()) {
            case REJECTED_AT -> by(RejectedTemplate::rejectedAt, descending);
            case "submittedAt" -> by(RejectedTemplate::submittedAt, descending);
            case "templateName" -> by(RejectedTemplate::templateName, descending);
            default -> throw new InvalidRequestException("sort: cannot sort by '" + sort
                    + "'; use rejectedAt, submittedAt or templateName");
        };
    }

    private static <U extends Comparable<? super U>> Comparator<RejectedTemplate> by(
            Function<RejectedTemplate, U> key, boolean descending) {
        Comparator<U> values = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
        return Comparator.comparing(key, Comparator.nullsLast(values));
    }

    // ── files ───────────────────────────────────────────────────────────────

    private static Format format(String value) {
        return Format.parse(value).orElseThrow(() ->
                new InvalidRequestException("format: '" + value + "' is not a file format; use CSV or XLSX"));
    }

    private static ReportFile file(String name, LocalDate from, LocalDate to, Format type, Body body) {
        return new ReportFile("%s-%s-to-%s.%s".formatted(name, from, to, type.extension()), type.contentType(), body);
    }

    private static void logged(String what, Format type, ReportScope scope, int rows) {
        log.info("Template {} export format={} organizations={} projectId={} rows={}", what, type,
                scope.organizationIds(), scope.projectId(), rows);
    }

    private <T> void write(OutputStream out, Format type, String sheetName, List<String> headers, List<T> rows,
                           Function<T, List<Object>> cells) throws IOException {
        try (SpreadsheetWriterPort.Sheet sheet = files.open(type, out, sheetName, headers)) {
            for (T row : rows) {
                sheet.row(cells.apply(row));
            }
        }
    }

    private static List<String> approvalHeaders(boolean byProject) {
        return byProject
                ? List.of("Organization ID", "Project ID", "Submitted", "Approved", "Rejected", "Failed", "Paused",
                        "Disabled", "Approval rate %")
                : List.of("Organization ID", "Submitted", "Approved", "Rejected", "Failed", "Paused", "Disabled",
                        "Approval rate %");
    }

    private static List<String> rejectionHeaders(ZoneId zone) {
        return List.of("Template ID", "Template", "Category", "Language", "Organization ID", "Project ID", "Reason",
                "Reason detail", "Submitted at (" + zone.getId() + ")", "Rejected at (" + zone.getId() + ")");
    }

    private static List<Object> rejectionCells(RejectedTemplate r, ZoneId zone) {
        return Arrays.asList(r.templateId(), r.templateName(), r.category(), r.language(), r.organizationId(),
                r.projectId(), r.reason(), r.reasonDetail(), local(r.submittedAt(), zone), local(r.rejectedAt(), zone));
    }

    private static LocalDateTime local(Instant value, ZoneId zone) {
        return value == null ? null : LocalDateTime.ofInstant(value, zone).withNano(0);
    }
}
